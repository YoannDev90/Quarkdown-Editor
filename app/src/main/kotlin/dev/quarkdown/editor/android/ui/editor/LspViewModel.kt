package dev.quarkdown.editor.android.ui.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.diagnostics.CrashReporter
import dev.quarkdown.editor.android.document.DocumentRepository
import dev.quarkdown.editor.android.lsp.DocInstaller
import dev.quarkdown.editor.android.lsp.DocumentNavigator
import dev.quarkdown.editor.android.lsp.QdLanguageService
import dev.quarkdown.editor.android.lsp.contentText
import dev.quarkdown.editor.document.DocumentIntentBus
import dev.quarkdown.editor.document.DocumentReference
import dev.quarkdown.editor.editor.insertedTrigger
import dev.quarkdown.editor.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextEdit
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "QdLspVm"

/** Serveur : sync Full + debounce frappe. */
private const val DID_CHANGE_DEBOUNCE_MS = 300L

private const val REQUEST_TIMEOUT_MS = 3_000L

/** Longueur maximale de l'aperçu de ligne dans un libellé de définition. */
private const val LABEL_SNIPPET_MAX = 40

/** Démarrage du LSP : nombre maximal de tentatives (backoff linéaire). */
private const val START_MAX_ATTEMPTS = 4

/** Délai de base du backoff de démarrage, multiplié par la tentative. */
private const val START_RETRY_BASE_MS = 2_000L

/**
 * Édits de formatage à la frappe, calculés pour [baseText] (garde de
 * fraîcheur : si le texte a changé depuis, l'éditeur les ignore).
 */
data class PendingFormatting(
    val baseText: String,
    val cursor: Int,
    val edits: List<TextEdit>,
)

/** Liste de complétion à afficher, ancrée à l'offset curseur de la requête. */
data class CompletionPopup(
    val items: List<CompletionItem>,
    val offset: Int,
)

/** Contenu `textDocument/hover` à afficher, ancré à l'offset curseur de la requête. */
data class HoverPopup(
    val content: String,
    val offset: Int,
)

/**
 * Cible de go-to-definition parmi plusieurs, avec un libellé prêt à afficher
 * (`Ligne N : aperçu`). [location] porte l'URI + la range LSP cible.
 */
data class DefinitionChoice(
    val label: String,
    val location: Location,
)

/**
 * Demande d'ouverture d'un fichier référencé par le document (`.read {…}`).
 *
 * La « définition » d'une référence de fichier est dans un autre document :
 * l'éditeur l'ouvre dans un onglet.
 */
data class FileReferenceRequest(
    /** Chemin référencé, relatif au dossier de travail du compilateur. */
    val path: String,
)

/**
 * Orchestre le LSP embarqué : ouverture du document, `didChange` debouncé,
 * requêtes completion/hover/definition/symbols et état des diagnostics.
 */
@OptIn(FlowPreview::class)
class LspViewModel(
    private val application: Application,
) : AndroidViewModel(application) {
    private val documentFile: File = documentFileOf(application)
    private val documentRepository = DocumentRepository(application)

    /** URI fallback : fichier démo embarqué (mode sans SAF). */
    private val fallbackUri: String = Uri.fromFile(documentFile).toString()

    /**
     * URI du document courant suivie par le LSP (SAF ou fallback).
     * [currentUri] est écrite par le collecteur `uriFlow` (thread IO) et lue
     * par le pipeline d'édition (thread IO) : `@Volatile` pour la visibilité.
     */
    @Volatile
    private var currentUri: String = fallbackUri

    private val _documentUri = MutableStateFlow(fallbackUri)

    /** URI LSP du document courant — change à l'ouverture/fermeture d'un document SAF. */
    val documentUri: StateFlow<String> = _documentUri.asStateFlow()

    private val executor = QdLanguageService.createExecutor()

    @Volatile
    private var service: QdLanguageService? = null

    @Volatile
    private var lastPushedText: String? = null

    /**
     * Sérialise [push] : plusieurs coroutines IO (debounce, hover, définition…)
     * poussent le texte ; sans verrou, un texte plus ancien pouvait écraser un
     * plus récent et figer les diagnostics.
     */
    private val pushMutex = Mutex()

    @Volatile
    private var latestValue: TextFieldValue? = null

    /** Éditeur → pipeline débouncé (buffer 1 : on ne garde que la dernière valeur). */
    private val edits =
        MutableSharedFlow<TextFieldValue>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    private val _diagnostics = MutableStateFlow<List<Diagnostic>>(emptyList())
    val diagnostics: StateFlow<List<Diagnostic>> = _diagnostics.asStateFlow()

    private val _completions = MutableStateFlow<CompletionPopup?>(null)
    val completions: StateFlow<CompletionPopup?> = _completions.asStateFlow()

    private val _hover = MutableStateFlow<HoverPopup?>(null)
    val hover: StateFlow<HoverPopup?> = _hover.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /**
     * Navigation demandée (go-to-definition / symbole) : l'éditeur doit appliquer
     * cette valeur à l'`BasicTextField` (texte inchangé + nouvelle sélection) puis
     * appeler [clearNavigation]. `EditorViewModel.onValueChange` notifie le LSP
     * en écho, sans `didChange` inutile (texte identique).
     */
    private val _navigation = MutableStateFlow<TextFieldValue?>(null)
    val navigation: StateFlow<TextFieldValue?> = _navigation.asStateFlow()

    private val _formatting = MutableStateFlow<PendingFormatting?>(null)

    /** Édits de `textDocument/onTypeFormatting` à appliquer par l'éditeur. */
    val formatting: StateFlow<PendingFormatting?> = _formatting.asStateFlow()

    /** Plusieurs définitions trouvées : choix à afficher, null sinon. */
    private val _definitionChoices = MutableStateFlow<List<DefinitionChoice>?>(null)
    val definitionChoices: StateFlow<List<DefinitionChoice>?> = _definitionChoices.asStateFlow()

    /** Symboles du document (`textDocument/documentSymbol`). */
    private val _symbols = MutableStateFlow<List<DocumentSymbol>>(emptyList())
    val symbols: StateFlow<List<DocumentSymbol>> = _symbols.asStateFlow()

    /** True tant que la popup de symboles doit rester affichée. */
    private val _symbolsVisible = MutableStateFlow(false)
    val symbolsVisible: StateFlow<Boolean> = _symbolsVisible.asStateFlow()

    /**
     * Fichier référencé sous le curseur, à ouvrir dans un onglet (null sinon).
     *
     * Émis par [goToDefinition] quand le curseur est sur une référence de
     * fichier (`.read {…}`, `.include {…}`, `.csv {…}`, `.bibliography {…}` ou
     * un lien markdown vers un fichier local).
     */
    private val _fileReference = MutableStateFlow<FileReferenceRequest?>(null)
    val fileReference: StateFlow<FileReferenceRequest?> = _fileReference.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val svc = startServiceWithRetry() ?: return@launch
            service = svc
            // Un switch de document a pu avoir lieu pendant l'initialisation.
            val target = currentUri
            if (svc.documentUri != target) runCatching { svc.reopen(target) }
            _ready.value = true

            viewModelScope.launch { svc.notices.collect { _notice.value = it.message } }
            viewModelScope.launch {
                svc.diagnostics.collect { byUri -> _diagnostics.value = byUri[svc.documentUri].orEmpty() }
            }

            // Frappe éventuelle pendant l'initialisation (extraction des docs + initialize).
            latestValue?.let { handleChange(svc, it) }

            edits.debounce(DID_CHANGE_DEBOUNCE_MS).collect { value -> handleChange(svc, value) }
        }

        // § SAF : suit l'URI du document courant (DocumentRepository, sans
        // dépendre d'EditorViewModel — voir plan4 §1).
        viewModelScope.launch(Dispatchers.IO) {
            documentRepository.uriFlow.collect { uri -> switchDocument(uri) }
        }

        // §2 best-effort : texte partagé (ACTION_SEND). Le bus est réinitialisé
        // par EditorViewModel après collecte — abonnement en best-effort ; le
        // contrat fiable reste l'appel à onValueChanged au chargement
        // programmatique (documenté dans le rapport, agent 3).
        viewModelScope.launch(Dispatchers.IO) {
            DocumentIntentBus.sharedText.collect { text ->
                onValueChanged(TextFieldValue(text = text, selection = TextRange(text.length)))
            }
        }
    }

    /** Démarre le serveur avec retry (backoff linéaire), null si échec définitif. */
    private suspend fun startServiceWithRetry(): QdLanguageService? {
        var attempt = 1
        while (true) {
            val result = runCatching { startService() }
            val svc = result.getOrNull()
            if (svc != null) return svc
            val error = result.exceptionOrNull()
            Logger.w(TAG, application.getString(R.string.lsp_unavailable_attempt, attempt), error)
            _notice.value =
                application.getString(
                    R.string.lsp_unavailable,
                    error?.message ?: error?.javaClass?.simpleName,
                )
            if (attempt >= START_MAX_ATTEMPTS) return null
            delay(START_RETRY_BASE_MS * attempt)
            attempt++
        }
    }

    private suspend fun startService(): QdLanguageService {
        val quarkdownDirectory = withContext(Dispatchers.IO) { DocInstaller.install(application) }
        val svc = QdLanguageService(quarkdownDirectory, executor, currentUri)
        svc.initialize()
        return svc
    }

    /**
     * Bascule le LSP vers le document [safUri] (null → fichier fallback).
     *
     * Séquence : `didClose` de l'ancien via [QdLanguageService.reopen] → URI
     * nouvelle → réouverture immédiate avec le contenu disque (`didChange`
     * auto-open). L'état édition est invalidé : [latestValue] et
     * [lastPushedText] ne correspondent plus au nouveau fichier (§2 — les
     * chargements programmatiques n'intersectent pas `onValueChanged`).
     */
    private suspend fun switchDocument(safUri: String?) {
        val target = safUri ?: fallbackUri
        if (target == currentUri) return
        currentUri = target
        _documentUri.value = target

        // L'ancien texte/diagnostics ne correspondent plus au nouveau fichier.
        pushMutex.withLock { lastPushedText = null }
        latestValue = null
        _diagnostics.value = emptyList()
        _completions.value = null
        _hover.value = null
        _definitionChoices.value = null
        _symbols.value = emptyList()
        _symbolsVisible.value = false

        val svc = service ?: return // pas encore démarré : startService lira currentUri
        runCatching { svc.reopen(target) }.onFailure { Logger.w(TAG, application.getString(R.string.lsp_reopen_failed), it) }
        // Réouvre tout de suite avec le contenu du nouveau fichier.
        readDiskText(target)?.let { text -> push(svc, text) }
    }

    /** Texte courant : mémoire éditeur d'abord, sinon relu depuis le disque. */
    private suspend fun resolveText(): String? {
        latestValue?.text?.let { return it }
        return withContext(Dispatchers.IO) { readDiskText(currentUri) }
    }

    /** Lecture synchrone du document courant (SAF `content://` ou `file://`). */
    private fun readDiskText(uri: String): String? = runCatching { documentRepository.readText(Uri.parse(uri)) }.getOrNull()

    /** Appelé à chaque frappe / mouvement de curseur de l'éditeur. */
    fun onValueChanged(value: TextFieldValue) {
        latestValue = value
        edits.tryEmit(value)
    }

    /**
     * Demande les édits de formatage à la frappe (Entrée) pour [value].
     *
     * Le texte est poussé immédiatement (`didChange`) pour que le serveur
     * calcule sur la version exacte ; les édits sont exposés via [formatting]
     * puis appliqués par l'éditeur.
     */
    fun requestOnTypeFormatting(value: TextFieldValue) {
        viewModelScope.launch(Dispatchers.IO) {
            val svc = service ?: return@launch
            if (!push(svc, value.text)) return@launch
            val position = QdLanguageService.positionAt(value.text, value.selection.end)
            val edits =
                runCatching {
                    svc.onTypeFormatting(position.line, position.character).get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }.getOrElse {
                    if (it !is CancellationException) Logger.d(TAG, application.getString(R.string.lsp_format_failed), it)
                    emptyList()
                }
            if (edits.isNotEmpty()) _formatting.value = PendingFormatting(value.text, value.selection.end, edits)
        }
    }

    /** Efface les édits de formatage une fois appliqués ou périmés. */
    fun consumeFormatting() {
        _formatting.value = null
    }

    /** Long-press sur l'éditeur : `textDocument/hover` à la position du curseur. */
    fun requestHover(value: TextFieldValue) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            push(svc, value.text)
            val position = QdLanguageService.positionAt(value.text, value.selection.end)
            val content = fetchHoverContent(svc, value.text, position)
            _hover.value = content?.let { HoverPopup(it, value.selection.end) }
        }
    }

    /** Contenu markdown du hover, ou null (erreur/timeout/sans doc). */
    private suspend fun fetchHoverContent(
        svc: QdLanguageService,
        text: String,
        position: Position,
    ): String? =
        runCatching {
            svc
                .hover(position.line, position.character)
                .get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .contentText()
        }.getOrElse {
            if (it !is CancellationException) Logger.d(TAG, application.getString(R.string.lsp_hover_failed), it)
            null
        }

    fun dismissCompletions() {
        _completions.value = null
    }

    fun dismissHover() {
        _hover.value = null
    }

    /**
     * Go-to-definition à la position LSP [position].
     *
     * Trois cas, dans l'ordre :
     * 1. le curseur est sur une **référence de fichier** (`.read {…}`…) : la
     *    définition est dans un autre document, l'ouverture est demandée à
     *    l'éditeur via [fileReference] ;
     * 2. le serveur répond (`textDocument/definition`) : cibles du document
     *    courant, ou notice « fichier externe non supporté » ;
     * 3. sinon le repli client intra-document ([DocumentNavigator.definitions] :
     *    ancres `](#id)` → titres, appel de fonction → autres occurrences).
     */
    suspend fun goToDefinition(position: Position): List<Location> {
        val text = resolveText().orEmpty()
        val offset = QdLanguageService.offsetAt(text, position.line, position.character)

        DocumentReference.fileReferenceAt(text, offset)?.let { path ->
            _fileReference.value = FileReferenceRequest(path)
            return emptyList()
        }

        val svc = service
        if (svc != null) push(svc, text)
        val serverLocations =
            if (svc == null) {
                emptyList()
            } else {
                runCatching {
                    svc
                        .definition(position.line, position.character)
                        .get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }.getOrElse {
                    if (it !is CancellationException) Logger.d(TAG, application.getString(R.string.lsp_definition_failed), it)
                    emptyList()
                }
            }
        val sameDocument = serverLocations.filter { it.uri == currentUri }
        if (sameDocument.isNotEmpty()) return sameDocument
        if (serverLocations.isNotEmpty()) {
            _notice.value = application.getString(R.string.lsp_external_unsupported)
            return emptyList()
        }
        return DocumentNavigator.definitions(text, currentUri, offset)
    }

    /** Consomme la demande d'ouverture d'un fichier référencé. */
    fun consumeFileReference() {
        _fileReference.value = null
    }

    /** Symboles du document : serveur d'abord, puis repli [DocumentNavigator.symbols]. */
    suspend fun documentSymbols(): List<DocumentSymbol> {
        val text = resolveText().orEmpty()
        val svc = service
        if (svc != null) push(svc, text)
        val serverSymbols =
            if (svc == null) {
                emptyList()
            } else {
                runCatching {
                    svc.documentSymbols().get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }.getOrElse {
                    if (it !is CancellationException) Logger.d(TAG, application.getString(R.string.lsp_symbols_failed), it)
                    emptyList()
                }
            }
        return serverSymbols.ifEmpty { DocumentNavigator.symbols(text) }
    }

    /**
     * Lance [block] hors du thread principal : une exception inattendue devient
     * une notice (et une trace), jamais un crash de l'application — la
     * navigation LSP manipule des données de serveur et de mise en page.
     */
    private fun launchGuarded(
        failureMessage: Int,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (error is VirtualMachineError) throw error
                Logger.w(TAG, application.getString(failureMessage), error)
                CrashReporter.record(error, "launchGuarded")
                _notice.value = application.getString(failureMessage)
            }
        }
    }

    /** Bouton « Définition » : une cible → navigation directe, plusieurs → choix. */
    fun requestDefinition(value: TextFieldValue) {
        latestValue = value
        Logger.d(TAG, "definition request at ${value.selection.end}")
        launchGuarded(R.string.lsp_definition_failed) {
            _definitionChoices.value = null
            val position = QdLanguageService.positionAt(value.text, value.selection.end)
            val locations = goToDefinition(position)
            Logger.d(TAG, "definition locations=${locations.size}")
            when (locations.size) {
                0 -> handleNoDefinition(value, position)
                1 -> navigateTo(value.text, locations.first())
                else -> {
                    Logger.d(TAG, "definition choices=${locations.size}")
                    _definitionChoices.value =
                        locations.map { DefinitionChoice(definitionLabel(value.text, it), it) }
                }
            }
        }
    }

    /**
     * Aucune [Location] trouvée : si le curseur est sur une fonction stdlib
     * (doc hors document, non adressable comme Location), sa documentation
     * markdown est affichée via le hover comme feedback de navigation.
     */
    private suspend fun handleNoDefinition(
        value: TextFieldValue,
        position: Position,
    ) {
        val svc = service
        val documentation = if (svc != null) fetchHoverContent(svc, value.text, position) else null
        if (documentation != null) {
            _hover.value = HoverPopup(documentation, value.selection.end)
            _notice.value = application.getString(R.string.lsp_stdlib_doc)
        } else if (_notice.value == null) {
            _notice.value = application.getString(R.string.lsp_no_definition)
        }
    }

    /** Sélection dans la popup de choix de définition : navigation directe. */
    fun selectDefinition(choice: DefinitionChoice) {
        _definitionChoices.value = null
        launchGuarded(R.string.lsp_definition_failed) {
            val text = resolveText() ?: return@launchGuarded
            navigateTo(text, choice.location)
        }
    }

    fun dismissDefinitionChoices() {
        _definitionChoices.value = null
    }

    /** Bouton « Symboles » : charge les symboles puis rend la popup visible. */
    fun requestSymbols() {
        launchGuarded(R.string.lsp_symbols_failed) {
            if (resolveText() == null) return@launchGuarded
            _symbols.value = documentSymbols()
            _symbolsVisible.value = true
        }
    }

    /** Clic sur un symbole : masque la popup et place le curseur sur sa sélection. */
    fun navigateToSymbol(symbol: DocumentSymbol) {
        _symbolsVisible.value = false
        viewModelScope.launch(Dispatchers.IO) {
            val text = resolveText() ?: return@launch
            val start = symbol.selectionRange?.start ?: symbol.range?.start ?: return@launch
            navigateToOffset(text, QdLanguageService.offsetAt(text, start.line, start.character))
        }
    }

    fun dismissSymbols() {
        _symbolsVisible.value = false
    }

    /** À appeler par l'éditeur une fois [_navigation] appliqué. */
    fun clearNavigation() {
        _navigation.value = null
    }

    /** Place le curseur à l'offset de démarrage de [location] (même document). */
    private fun navigateTo(
        text: String,
        location: Location,
    ) {
        val range = location.range ?: return
        navigateToOffset(text, QdLanguageService.offsetAt(text, range.start.line, range.start.character))
    }

    private fun navigateToOffset(
        text: String,
        offset: Int,
    ) {
        _navigation.value = TextFieldValue(text = text, selection = TextRange(offset))
    }

    /** Libellé d'une cible de définition : `Ligne N : aperçu de la ligne`. */
    private fun definitionLabel(
        text: String,
        location: Location,
    ): String {
        val line = location.range?.start?.line ?: 0
        val lineText =
            text
                .lineSequence()
                .elementAtOrNull(line)
                ?.trim()
                .orEmpty()
        val snippet =
            lineText.take(LABEL_SNIPPET_MAX).let {
                if (lineText.length > LABEL_SNIPPET_MAX) "$it…" else it
            }
        return if (snippet.isEmpty()) {
            application.getString(R.string.lsp_line, line + 1)
        } else {
            application.getString(R.string.lsp_line_snippet, line + 1, snippet)
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    private suspend fun handleChange(
        svc: QdLanguageService,
        value: TextFieldValue,
    ) {
        val text = value.text
        val previous = lastPushedText
        if (previous == text) return // seule la sélection a bougé
        if (!push(svc, text)) return

        val refresh = insertedTrigger(previous, text) != null || _completions.value != null
        if (refresh) requestCompletion(svc, value)
    }

    private suspend fun push(
        svc: QdLanguageService,
        text: String,
    ): Boolean =
        pushMutex.withLock {
            if (lastPushedText == text) return@withLock true
            runCatching {
                svc.didChange(text) // 1er appel → didOpen côté serveur
                lastPushedText = text
                true
            }.getOrElse {
                Logger.w(TAG, application.getString(R.string.lsp_change_failed), it)
                false
            }
        }

    private suspend fun requestCompletion(
        svc: QdLanguageService,
        value: TextFieldValue,
    ) {
        val position = QdLanguageService.positionAt(value.text, value.selection.end)
        val items =
            runCatching {
                svc
                    .completion(position.line, position.character)
                    .get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }.getOrElse {
                if (it !is CancellationException) Logger.d(TAG, application.getString(R.string.lsp_completion_failed), it)
                null
            }
        _completions.value = items?.takeIf { it.isNotEmpty() }?.let { CompletionPopup(it, value.selection.end) }
    }

    override fun onCleared() {
        val svc = service
        // shutdown() peut attendre le serveur : jamais sur le thread principal.
        CoroutineScope(Dispatchers.IO).launch {
            if (svc != null) svc.shutdown() else executor.shutdownNow()
        }
        super.onCleared()
    }
}
