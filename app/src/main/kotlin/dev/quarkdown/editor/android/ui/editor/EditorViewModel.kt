package dev.quarkdown.editor.android.ui.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.document.DocumentRepository
import dev.quarkdown.editor.android.document.EditorConfigResolver
import dev.quarkdown.editor.android.document.RecentEntry
import dev.quarkdown.editor.android.document.RecentStore
import dev.quarkdown.editor.android.document.TabSessionStore
import dev.quarkdown.editor.document.DocTab
import dev.quarkdown.editor.document.DocumentIntentBus
import dev.quarkdown.editor.document.DocumentReference
import dev.quarkdown.editor.document.EditorConfigPrefs
import dev.quarkdown.editor.document.PersistedSession
import dev.quarkdown.editor.document.PersistedTab
import dev.quarkdown.editor.document.applyEditorConfig
import dev.quarkdown.editor.platform.ContextAssetLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Asset du document de demonstration principal (renommé `document.qd` au seeding). */
private const val DEMO_MAIN_ASSET = "demo/demo.qd"

/**
 * Assets du document de demonstration emballé dans l'APK (chemins relatifs a `documents/`).
 * Le fichier principal devient `document.qd` ; les compagnons (.txt, .csv, .bib, .json,
 * .qd inclus) gardent leur nom pour que les chemins relatifs du demo restent valides.
 */
private val DEMO_ASSETS =
    listOf(
        DEMO_MAIN_ASSET,
        "demo/intro.qd",
        "demo/glossary.qd",
        "demo/credits.qd",
        "demo/appendix.qd",
        "demo/demo.txt",
        "demo/demo.csv",
        "demo/demo.bib",
        "demo/data.json",
    )

private val demoSeedLock = Any()

/** Vrai des que le demo de ce process a ete resynchronise (une seule ecriture par lancement). */
private var demoSeededThisProcess = false

/**
 * Recopie les assets `demo/` (fichier principal renomme `document.qd`) dans
 * `filesDir/documents/`, **a chaque lancement du process** : les assets APK
 * gagnent toujours, une modification locale du demo est ecrasee. Les fichiers
 * sont extraits cote a cote pour que les chemins relatifs du demo (`.read`,
 * `.csv`, `.bibliography`) restent valides.
 *
 * Le garde [demoSeededThisProcess] evite une double ecriture dans le meme
 * process (EditorViewModel et LspViewModel appellent tous deux
 * [documentFileOf] a leur construction).
 */
private fun seedDemoAssets(
    application: Application,
    documentFile: File,
) {
    synchronized(demoSeedLock) {
        if (demoSeededThisProcess && documentFile.exists() && documentFile.length() > 0) return
        demoSeededThisProcess = true
        val loader = ContextAssetLoader(application)
        val directory = documentFile.parentFile ?: return
        for (assetPath in DEMO_ASSETS) {
            // Seul l'asset principal devient `document.qd` ; les autres .qd
            // (fichiers inclus/sous-document) gardent leur nom de base.
            val name =
                if (assetPath == DEMO_MAIN_ASSET) {
                    documentFile.name
                } else {
                    assetPath.substringAfterLast('/')
                }
            val target = File(directory, name)
            loader.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}

/** Document édité par défaut (partagé avec le LSP pour l'URI du texte). */
internal fun documentFileOf(application: Application): File =
    File(ContextAssetLoader(application).workingDirectory)
        .apply { mkdirs() }
        .let { File(it, "document.qd") }
        .also { seedDemoAssets(application, it) }

/** Plafond d'onglets simultanés : au-delà, l'ouverture est refusée (plan 6 §1). */
private const val MAX_TABS = 8

/**
 * État complet d'un onglet — **registry interne hors StateFlow**.
 *
 * Seules les métadonnées ([DocTab]) sont exposées à Compose : le texte n'est
 * jamais publié ici, il ne recompose donc qu'aux bascules d'onglet et aux
 * transitions dirty, pas à chaque frappe.
 *
 * @property ownsFallback seul onglet autorisé à écrire sur le fichier démo
 * interne : le rôle est exclusif, un abandon de grant le transfère.
 * @property config `.editorconfig` résolu pour ce document (défauts si absent)
 * @property savedText contenu du dernier load/save réussi ; null = onglet vierge
 */
private class TabState(
    val id: String,
    var uri: String?,
    var name: String,
    var text: String,
    var selection: TextRange,
    var isSaved: Boolean,
    var savedText: String?,
    var ownsFallback: Boolean,
    var config: EditorConfigPrefs = EditorConfigPrefs(),
)

/** Contenu lu au démarrage depuis une URI SAF (texte + nom affiché). */
private data class LoadedContent(
    val text: String,
    val displayName: String?,
)

/**
 * ViewModel éditeur : **documents multiples en onglets**.
 *
 * Chaque ouverture (SAF, arbre, récents, intent VIEW/EDIT, partage) crée son
 * onglet — aucune ouverture n'écrase le buffer courant, il reste dans son onglet
 * avec ses modifications. L'état affiché par l'UI (`value`, `text`, `currentUri`,
 * `isSaved`, `savedText`, `isReadOnly`, `editorConfig`) est une **projection de
 * l'onglet actif** : LSP, preview, sauvegarde et barre d'actions existantes
 * continuent de fonctionner sans changement.
 */
class EditorViewModel(
    application: Application,
) : AndroidViewModel(application) {
    /** [AndroidViewModel.getApplication] ne expose pas `application` : référence locale. */
    private val app: Application = application

    val documentFile: File = documentFileOf(application)

    private val documentRepository = DocumentRepository(application)
    private val recentStore = RecentStore(application)
    private val sessionStore = TabSessionStore(application)

    /** Tant que le chargement initial n'est pas terminé, on n'écrase pas la session. */
    private var restoringSession = true

    /** Registry des onglets, dans l'ordre d'ouverture (buffers inclus). */
    private val registry = LinkedHashMap<String, TabState>()
    private var tabSequence = 0

    private val _tabs = MutableStateFlow<List<DocTab>>(emptyList())
    val tabs: StateFlow<List<DocTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    /** Texte + sélection (position curseur UTF-16, utilisée par le LSP) — onglet actif. */
    private val _value = MutableStateFlow(TextFieldValue(""))
    val value: StateFlow<TextFieldValue> = _value.asStateFlow()

    /**
     * Ligne (1-based) demandée par un appelant externe (résultat de recherche
     * multi-fichiers) ; consommée par l'écran éditeur une fois le texte chargé.
     */
    private val _pendingJumpLine = MutableStateFlow<Int?>(null)
    val pendingJumpLine: StateFlow<Int?> = _pendingJumpLine.asStateFlow()

    /** Texte seul, dérivé de [value] (sauvegarde / usages hors curseur). */
    val text: StateFlow<String> =
        _value
            .map { it.text }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /**
     * Texte d'un onglet **quelconque**, pour la preview d'un onglet non
     * sélectionné : [text] ne porte que l'onglet actif. Le buffer du projet
     * n'est pas forcément synchro avec [_value] (édit en cours), d'où la
     * priorité donnée à [_value] quand [tabId] est l'onglet actif.
     */
    fun textOf(tabId: String): String? = if (tabId == _activeTabId.value) _value.value.text else registry[tabId]?.text

    private val _isSaved = MutableStateFlow(true)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    private val _currentUri = MutableStateFlow<String?>(null)
    val currentUri: StateFlow<String?> = _currentUri.asStateFlow()

    /**
     * Document ouvert en lecture seule (grant SAF sans permission d'écriture).
     * Dérivé de [currentUri] : recalculé à chaque changement d'URI, faux en
     * mode fallback démo. L'UI grise « Enregistrer » ; « Enregistrer sous… »
     * reste actif (il écrit sur une nouvelle URI).
     */
    val isReadOnly: StateFlow<Boolean> =
        currentUri
            .map { uriString ->
                uriString != null && !documentRepository.isWritable(Uri.parse(uriString))
            }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Contenu de l'onglet actif au dernier load/save réussi (base du diff). */
    private val _savedText = MutableStateFlow<String?>(null)
    val savedText: StateFlow<String?> = _savedText.asStateFlow()

    private val _editorConfig = MutableStateFlow(EditorConfigPrefs())
    val editorConfig: StateFlow<EditorConfigPrefs> = _editorConfig.asStateFlow()

    /** Signal unique de rechargement : ++ à chaque switch/new/open (reset undo). */
    private val _loadGeneration = MutableStateFlow(0)
    val loadGeneration: StateFlow<Int> = _loadGeneration.asStateFlow()

    /** URI perdue dont le grant doit être redonné (null = rien en attente). */
    private val _regrantRequest = MutableStateFlow<String?>(null)
    val regrantRequest: StateFlow<String?> = _regrantRequest.asStateFlow()
    private var regrantTabId: String? = null

    /** Arbre SAF mémorisé et toujours granté (« Parcourir… » du menu Ouvrir). */
    private val _persistedTreeUri = MutableStateFlow<String?>(null)
    val persistedTreeUri: StateFlow<String?> = _persistedTreeUri.asStateFlow()

    /**
     * Vrai une fois [restorePersistedTree] executed : l'UI sait alors si un
     * arbre SAF est disponible ou si elle doit retomber sur le workspace
     * interne (racine `file://`).
     */
    private val _treeRestored = MutableStateFlow(false)
    val treeRestored: StateFlow<Boolean> = _treeRestored.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var autosaveJob: Job? = null

    init {
        viewModelScope.launch {
            loadInitialTab()
            restorePersistedTree()
            startAutosave()
            // Intents après la création du premier onglet : l'ordre de création
            // des onglets reste déterministe au démarrage.
            launch {
                DocumentIntentBus.intents.collect { uriString ->
                    openFromUri(Uri.parse(uriString))
                    DocumentIntentBus.reset()
                }
            }
            launch {
                DocumentIntentBus.sharedText.collect { sharedText ->
                    onSharedTextReceived(sharedText)
                    DocumentIntentBus.reset()
                }
            }
        }
    }

    /** Efface le message d'erreur transitoire (appelé par l'UI après affichage). */
    fun consumeLastError() {
        _lastError.value = null
    }

    /** Consomme la demande de re-grant (annulation de la snackbar ou URI écartée). */
    fun consumeRegrantRequest() {
        _regrantRequest.value = null
        regrantTabId = null
    }

    fun onValueChange(newValue: TextFieldValue) {
        val previous = _value.value
        _value.value = newValue
        // Déplacer le curseur ou la sélection ne modifie pas le document :
        // sans ce garde-fou, la navigation LSP (définition, symbole) salirait
        // l'onglet et déclencherait un brouillon de session.
        if (newValue.text == previous.text) return
        _isSaved.value = false
        val tab = activeTab()
        if (tab != null && tab.isSaved) {
            tab.isSaved = false
            publishTabs()
        }
    }

    fun onTextChange(newText: String) = onValueChange(TextFieldValue(newText))

    // ── Onglets ──────────────────────────────────────────────────────────────

    private fun activeTab(): TabState? = _activeTabId.value?.let { registry[it] }

    private fun publishTabs() {
        _tabs.value = registry.values.map { DocTab(it.id, it.uri, it.name, it.isSaved) }
        persistSession()
    }

    /**
     * Écrit l'état des onglets sur disque (métadonnées + brouillons). Appelé à
     * chaque changement structurel via [publishTabs] et au flush final
     * ([onCleared]). Sans effet avant la fin de la restauration, pour ne pas
     * écraser la session par un registry partiel.
     */
    private fun persistSession() {
        if (restoringSession) return
        val session = buildSession() ?: return
        viewModelScope.launch(Dispatchers.IO) { sessionStore.save(session) }
    }

    /** Instantané des onglets : l'actif prend le buffer vivant, les autres l'état stashé. */
    private fun buildSession(): PersistedSession? {
        if (registry.isEmpty()) return null
        val activeId = _activeTabId.value
        val tabs =
            registry.values.map { tab ->
                val isActive = tab.id == activeId
                val text = if (isActive) _value.value.text else tab.text
                val selection = if (isActive) _value.value.selection else tab.selection
                val isSaved = if (isActive) _isSaved.value else tab.isSaved
                // Un onglet modifié garde son buffer dans la session : sans ça,
                // un process tué avant sauvegarde perdrait les frappes.
                val draft = text.takeIf { !isSaved }
                when {
                    // Le fallback est relu depuis son fichier quand il est propre.
                    tab.ownsFallback ->
                        PersistedTab(null, tab.name, draft, selection.start, selection.end, ownsFallback = true)
                    tab.uri == null ->
                        PersistedTab(null, tab.name, text, selection.start, selection.end)
                    else ->
                        PersistedTab(tab.uri, tab.name, draft, selection.start, selection.end)
                }
            }
        val activeIndex = registry.keys.indexOf(activeId).coerceAtLeast(0)
        return PersistedSession(activeIndex, tabs)
    }

    private fun newTabState(
        uri: String?,
        name: String,
        text: String,
        isSaved: Boolean,
        savedText: String?,
        ownsFallback: Boolean,
    ): TabState =
        TabState(
            id = "tab-${tabSequence++}",
            uri = uri,
            name = name,
            text = text,
            selection = TextRange(text.length),
            isSaved = isSaved,
            savedText = savedText,
            ownsFallback = ownsFallback,
        )

    /** Vérifie le plafond [MAX_TABS] ; signale [lastError] et refuse au-delà. */
    private fun reserveTabSlot(): Boolean {
        if (registry.size < MAX_TABS) return true
        _lastError.value = app.getString(R.string.error_too_many_tabs)
        return false
    }

    /**
     * Rend [id] l'onglet actif : replique des projections, incrément de
     * [loadGeneration] et écriture de l'URI dans le DataStore — c'est cette
     * dernière qui pilote `DocumentRepository.uriFlow`, donc le `didClose` /
     * la réouverture côté LSP, sans rien changer au package LSP.
     */
    private fun activateTab(id: String) {
        val tab = registry[id] ?: return
        _activeTabId.value = id
        _value.value = TextFieldValue(tab.text, tab.selection)
        _isSaved.value = tab.isSaved
        _currentUri.value = tab.uri
        _savedText.value = tab.savedText
        _editorConfig.value = tab.config
        _loadGeneration.value = _loadGeneration.value + 1
        publishTabs()
        viewModelScope.launch {
            documentRepository.saveUri(tab.uri, tab.name)
            // Onglet sans URI : seul le propriétaire du fichier démo lit son
            // `.editorconfig` voisin ; un brouillon vierge reste aux défauts.
            val resolveUri =
                tab.uri ?: Uri.fromFile(documentFile).toString().takeIf { tab.ownsFallback }
            val resolved =
                withContext(Dispatchers.IO) {
                    EditorConfigResolver.resolve(app, resolveUri, tab.name)
                }
            tab.config = resolved
            if (_activeTabId.value == id) _editorConfig.value = resolved
        }
    }

    /**
     * Flush l'onglet actif s'il est dirty, puis replique son buffer dans la
     * registry : appelé avant toute bascule (switch, nouvel onglet, fermeture).
     */
    private suspend fun stashActiveTab() {
        val tab = activeTab() ?: return
        val current = _value.value
        if (!tab.isSaved) saveCurrent(current.text, tab)
        tab.text = current.text
        tab.selection = current.selection
        publishTabs()
    }

    /** Bascule vers un autre onglet déjà ouvert : flush de l'actif, pas de relecture disque. */
    fun switchTab(id: String) {
        if (_activeTabId.value == id || !registry.containsKey(id)) return
        viewModelScope.launch {
            if (!registry.containsKey(id)) return@launch
            stashActiveTab()
            activateTab(id)
        }
    }

    /**
     * Ouvre dans un onglet le fichier référencé par le document courant
     * (`.read {…}`, `.include {…}`, `.csv {…}`, `.bibliography {…}`).
     *
     * La résolution est relative au dossier de travail du compilateur
     * (`filesDir/documents`) : c'est là que le pipeline résout les chemins
     * relatifs, et là que vivent les fichiers compagnons du document de
     * démonstration. Un chemin qui sort de ce dossier est refusé.
     */
    fun openReferencedFile(path: String) {
        val base = ContextAssetLoader(app).workingDirectory
        val target = DocumentReference.resolve(File(base), path)
        if (target == null) {
            _lastError.value = app.getString(R.string.error_file_not_found, path)
            return
        }
        openFromUri(Uri.fromFile(target))
    }

    /** Ouvre un onglet vierge « Sans titre » (uri null, buffer vide). Refus au-delà de 8. */
    fun newTab() {
        if (!reserveTabSlot()) return
        viewModelScope.launch {
            if (!reserveTabSlot()) return@launch
            stashActiveTab()
            val tab =
                newTabState(
                    uri = null,
                    name = app.getString(R.string.untitled),
                    text = "",
                    isSaved = true,
                    savedText = null,
                    ownsFallback = false,
                )
            registry[tab.id] = tab
            publishTabs()
            activateTab(tab.id)
        }
    }

    /**
     * Ferme un onglet : flush silencieux si dirty (décision assumée, pas de
     * dialogue), retrait, bascule sur le voisin si c'était l'actif, et
     * nouvel onglet si c'était le dernier.
     */
    fun closeTab(id: String) {
        viewModelScope.launch {
            val tab = registry[id] ?: return@launch
            if (_activeTabId.value == id) {
                stashActiveTab()
            } else if (!tab.isSaved) {
                saveCurrent(tab.text, tab)
            }
            val wasActive = _activeTabId.value == id
            val order = registry.keys.toList()
            val index = order.indexOf(id)
            registry.remove(id)
            publishTabs()
            if (registry.isEmpty()) {
                val fresh =
                    newTabState(
                        uri = null,
                        name = app.getString(R.string.untitled),
                        text = "",
                        isSaved = true,
                        savedText = null,
                        ownsFallback = false,
                    )
                registry[fresh.id] = fresh
                publishTabs()
                activateTab(fresh.id)
            } else if (wasActive) {
                val remaining = registry.keys.toList()
                activateTab(remaining.getOrElse(index) { remaining.last() })
            }
        }
    }

    // ── Ouverture ────────────────────────────────────────────────────────────

    /**
     * Ouvre une URI SAF (fichier, arbre, récents, intent VIEW/EDIT) :
     * - URI déjà ouverte → bascule sur son onglet (les mods sont préservés) ;
     * - sinon → **nouvel onglet** chargé depuis le disque.
     *
     * Le buffer courant n'est jamais écrasé, il n'y a donc plus de dialogue
     * « Modifications non enregistrées » à cet endroit.
     */
    fun openFromUri(
        uri: Uri,
        jumpToLine: Int? = null,
    ) {
        val uriString = uri.toString()
        registry.values.firstOrNull { it.uri == uriString }?.let {
            switchTab(it.id)
            _pendingJumpLine.value = jumpToLine
            return
        }
        // Le fallback démo édite déjà filesDir/documents/document.qd : ouvrir
        // le même fichier depuis l'arbre bascule sur l'onglet existant plutôt
        // que d'en créer un second qui écraserait le buffer au prochain save.
        if (uri.scheme == "file" && uri.path == documentFile.path) {
            registry.values.firstOrNull { it.ownsFallback }?.let {
                switchTab(it.id)
                _pendingJumpLine.value = jumpToLine
                return
            }
        }
        if (!reserveTabSlot()) return
        viewModelScope.launch {
            if (!reserveTabSlot()) return@launch
            val loaded =
                try {
                    withContext(Dispatchers.IO) {
                        documentRepository.takePersistablePermission(uri)
                        val content = documentRepository.readText(uri)
                        if (content == null) {
                            null
                        } else {
                            val name = documentRepository.queryDisplayName(uri)
                            recentStore.add(
                                RecentEntry(
                                    uri = uriString,
                                    displayName = name ?: uri.lastPathSegment ?: app.getString(R.string.untitled),
                                    lastOpened = System.currentTimeMillis(),
                                ),
                            )
                            LoadedContent(content, name)
                        }
                    }
                } catch (_: Exception) {
                    // Permission révoquée / provider absent : signaler sans créer d'onglet.
                    null
                }
            if (loaded == null) {
                _lastError.value = app.getString(R.string.error_file_unreadable, uri.lastPathSegment ?: uri)
                return@launch
            }
            stashActiveTab()
            val tab =
                newTabState(
                    uri = uriString,
                    name = loaded.displayName ?: uri.lastPathSegment ?: app.getString(R.string.untitled),
                    text = loaded.text,
                    isSaved = true,
                    savedText = loaded.text,
                    ownsFallback = false,
                )
            registry[tab.id] = tab
            publishTabs()
            activateTab(tab.id)
            _pendingJumpLine.value = jumpToLine
        }
    }

    /** Demande un saut vers [line] dans l'onglet actif (aperçu → éditeur). */
    fun requestJumpToLine(line: Int) {
        _pendingJumpLine.value = line
    }

    /** Efface la ligne demandée par [openFromUri]. */
    fun consumePendingJumpLine() {
        _pendingJumpLine.value = null
    }

    /**
     * Reçoit le texte partagé via ACTION_SEND (pas d'URI) : nouvel onglet
     * brouillon, sans écraser le document en cours.
     */
    fun onSharedTextReceived(text: String) {
        viewModelScope.launch {
            if (!reserveTabSlot()) return@launch
            stashActiveTab()
            val tab =
                newTabState(
                    uri = null,
                    name = app.getString(R.string.untitled),
                    text = text,
                    isSaved = false,
                    savedText = null,
                    ownsFallback = false,
                )
            registry[tab.id] = tab
            publishTabs()
            activateTab(tab.id)
        }
    }

    /** Mémorise l'arbre SAF choisi (« Dossier… ») si le grant persistable est pris. */
    fun persistTree(uri: Uri) {
        viewModelScope.launch {
            val granted =
                withContext(Dispatchers.IO) {
                    documentRepository.takePersistablePermission(uri)
                    documentRepository.saveTreeUri(uri.toString())
                    documentRepository.hasPersistedGrant(uri.toString())
                }
            if (granted) {
                _persistedTreeUri.value = uri.toString()
            } else {
                documentRepository.saveTreeUri(null)
            }
        }
    }

    // ── Sauvegarde ───────────────────────────────────────────────────────────

    /** Sauvegarde manuelle de l'onglet actif (no-op sans URI courante). */
    fun saveToUri() {
        val tab = activeTab() ?: return
        if (tab.uri == null) return
        viewModelScope.launch { saveCurrent(_value.value.text, tab) }
    }

    /**
     * Sauvegarde immédiate du buffer courant (Ctrl+S). Contrairement à
     * [saveToUri], elle couvre aussi un onglet sans URI (démo interne,
     * brouillon) via [saveCurrent].
     */
    fun saveNow() {
        val tab = activeTab() ?: return
        viewModelScope.launch { saveCurrent(_value.value.text, tab) }
    }

    /**
     * Sauvegarde vers une nouvelle URI (issue de `CreateDocument`) : prend le
     * grant, écrit le contenu, puis l'URI est adoptée par l'onglet actif.
     * En cas d'échec l'URI courante n'est pas remplacée et le buffer reste dirty.
     */
    fun saveToNewUri(uri: Uri) {
        val tab = activeTab() ?: return
        viewModelScope.launch {
            val content = _value.value.text.applyEditorConfig(tab.config)
            val name =
                try {
                    withContext(Dispatchers.IO) {
                        documentRepository.takePersistablePermission(uri)
                        documentRepository.writeText(uri, content)
                        val displayName = documentRepository.queryDisplayName(uri)
                        recentStore.add(
                            RecentEntry(
                                uri = uri.toString(),
                                displayName = displayName ?: uri.lastPathSegment ?: app.getString(R.string.untitled),
                                lastOpened = System.currentTimeMillis(),
                            ),
                        )
                        displayName
                    }
                } catch (_: Exception) {
                    _lastError.value = app.getString(R.string.error_save_failed, uri.lastPathSegment ?: uri)
                    return@launch
                }
            tab.uri = uri.toString()
            if (name != null) tab.name = name
            markTabSaved(tab, content)
            syncProjection(tab)
            persistTab(tab)
        }
    }

    /**
     * Point unique de sauvegarde (débounce autosave, manuelle, flush d'onglet,
     * `onCleared`) : applique le `.editorconfig` de l'onglet, puis écrit sur la
     * cible — URI SAF, fichier démo interne (onglet propriétaire) ou, pour un
     * brouillon sans fichier, un simple point de sauvegarde en mémoire.
     */
    private suspend fun saveCurrent(
        content: String,
        tab: TabState,
    ) {
        val prepared = content.applyEditorConfig(tab.config)
        val uriBefore = tab.uri
        when {
            uriBefore != null -> writeUriTab(tab, Uri.parse(uriBefore), prepared)
            tab.ownsFallback -> writeFallbackTab(tab, prepared)
            else -> markTabSaved(tab, prepared)
        }
        syncProjection(tab)
        if (tab.uri != uriBefore) persistTab(tab)
    }

    /**
     * Écrit sur l'URI SAF de l'onglet :
     * - [SecurityException] (grant révoqué entre-temps) → demande de **re-grant**
     *   puis bascule en brouillon local, le buffer n'est jamais perdu ;
     * - autre échec → bascule en brouillon local sans re-grant.
     */
    private suspend fun writeUriTab(
        tab: TabState,
        uri: Uri,
        content: String,
    ) {
        try {
            withContext(Dispatchers.IO) {
                documentRepository.writeText(uri, content)
            }
            markTabSaved(tab, content)
        } catch (_: SecurityException) {
            _regrantRequest.value = uri.toString()
            regrantTabId = tab.id
            abandonToFallback(tab, content)
            _lastError.value = app.getString(R.string.error_regrant_access)
        } catch (_: Exception) {
            val name = uri.lastPathSegment ?: uri.toString()
            abandonToFallback(tab, content)
            _lastError.value = app.getString(R.string.error_save_draft_kept, name)
        }
    }

    /** L'onglet perd son URI (grant perdu / fichier inaccessible) et écrit sur le démo. */
    private suspend fun abandonToFallback(
        tab: TabState,
        content: String,
    ) {
        tab.uri = null
        claimFallback(tab)
        writeFallbackTab(tab, content)
    }

    /** Le fichier démo n'a qu'un seul écrivain : le rôle est exclusif. */
    private fun claimFallback(tab: TabState) {
        registry.values.forEach { if (it !== tab) it.ownsFallback = false }
        tab.ownsFallback = true
    }

    private suspend fun writeFallbackTab(
        tab: TabState,
        content: String,
    ) {
        withContext(Dispatchers.IO) {
            documentFile.writeText(content)
        }
        markTabSaved(tab, content)
    }

    private fun markTabSaved(
        tab: TabState,
        content: String,
    ) {
        tab.isSaved = true
        tab.savedText = content
        publishTabs()
    }

    /** Rejoue les projections si [tab] est encore l'onglet actif. */
    private fun syncProjection(tab: TabState) {
        if (_activeTabId.value != tab.id) return
        _isSaved.value = tab.isSaved
        _savedText.value = tab.savedText
        _currentUri.value = tab.uri
    }

    /** Persiste l'URI de l'onglet actif (pilote `uriFlow` → LSP, et le démarrage). */
    private fun persistTab(tab: TabState) {
        if (_activeTabId.value != tab.id) return
        viewModelScope.launch {
            documentRepository.saveUri(tab.uri, tab.name)
        }
    }

    /**
     * Re-grant : si l'URI rechoisie est bien celle perdue, elle redevient l'URI
     * de l'onglet concerné et son buffer est réécrit ; sinon on se contente de
     * consommer la demande (le brouillon local reste la cible).
     */
    fun onRegrantPicked(uri: Uri) {
        val target = _regrantRequest.value
        val tabId = regrantTabId
        consumeRegrantRequest()
        if (target == null || uri.toString() != target || tabId == null) return
        val tab = registry[tabId] ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                documentRepository.takePersistablePermission(uri)
            }
            val content =
                if (tab.id == _activeTabId.value) _value.value.text else tab.text
            tab.uri = target
            saveCurrent(content, tab)
            persistTab(tab)
        }
    }

    // ── Démarrage ────────────────────────────────────────────────────────────

    /**
     * Démarrage : restaure la session multi-onglets si possible, sinon retombe
     * sur le premier onglet historique (dernière URI SAF ou démo).
     */
    private suspend fun loadInitialTab() {
        try {
            if (restoreSession()) return
            loadDefaultTab()
        } finally {
            restoringSession = false
            persistSession()
        }
    }

    /**
     * Restaure les onglets persistés (URI, brouillons, sélection, onglet actif).
     * Les onglets SAF dont le grant a été révoqué sont ignorés s'ils n'ont pas
     * de texte mémorisé. Retourne faux si rien n'a pu être restauré.
     */
    private suspend fun restoreSession(): Boolean {
        val session = withContext(Dispatchers.IO) { sessionStore.load() } ?: return false
        val restored = ArrayList<TabState>(session.tabs.size)
        for (persisted in session.tabs.take(MAX_TABS)) {
            val tab = restoreTab(persisted, fallbackTaken = restored.any { it.ownsFallback }) ?: continue
            restored += tab
        }
        if (restored.isEmpty()) return false
        restored.forEach { registry[it.id] = it }
        publishTabs()
        val index = session.activeIndex.coerceIn(0, restored.lastIndex)
        activateTab(restored[index].id)
        return true
    }

    private suspend fun restoreTab(
        persisted: PersistedTab,
        fallbackTaken: Boolean,
    ): TabState? {
        val uriString = persisted.uri
        if (uriString != null) {
            val uri = Uri.parse(uriString)
            val loaded =
                try {
                    withContext(Dispatchers.IO) {
                        documentRepository.takePersistablePermission(uri)
                        documentRepository.readText(uri)?.let {
                            LoadedContent(it, documentRepository.queryDisplayName(uri))
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            val text = loaded?.text ?: persisted.text ?: return null
            // Session plus récente que le disque : le buffer est un brouillon.
            val draft = persisted.text?.takeIf { loaded != null && it != loaded.text }
            return restoreTabState(
                uri = if (loaded != null) uriString else null,
                name = loaded?.displayName ?: persisted.name,
                text = draft ?: text,
                isSaved = loaded != null && draft == null,
                savedText =
                    when {
                        loaded == null -> null
                        draft != null -> loaded.text
                        else -> text
                    },
                ownsFallback = false,
                persisted = persisted,
            )
        }
        if (persisted.ownsFallback && !fallbackTaken) {
            val onDisk =
                withContext(Dispatchers.IO) {
                    if (documentFile.exists()) documentFile.readText() else ""
                }
            val draft = persisted.text?.takeIf { it != onDisk }
            return restoreTabState(
                uri = null,
                name = persisted.name.ifBlank { documentFile.name },
                text = draft ?: onDisk,
                isSaved = draft == null,
                savedText = onDisk,
                ownsFallback = true,
                persisted = persisted,
            )
        }
        return restoreTabState(
            uri = null,
            name = persisted.name,
            text = persisted.text ?: "",
            isSaved = false,
            savedText = null,
            ownsFallback = false,
            persisted = persisted,
        )
    }

    private fun restoreTabState(
        uri: String?,
        name: String,
        text: String,
        isSaved: Boolean,
        savedText: String?,
        ownsFallback: Boolean,
        persisted: PersistedTab,
    ): TabState {
        val tab = newTabState(uri, name, text, isSaved, savedText, ownsFallback)
        val start = persisted.selectionStart.coerceIn(0, text.length)
        val end = persisted.selectionEnd.coerceIn(0, text.length)
        tab.selection = TextRange(minOf(start, end), maxOf(start, end))
        return tab
    }

    /**
     * Premier onglet historique : la dernière URI SAF persistée si elle est
     * lisible, sinon le document de démonstration (rôle d'écriture du fallback).
     */
    private suspend fun loadDefaultTab() {
        val persistedUri = documentRepository.uriFlow.first()
        if (persistedUri != null) {
            val uri = Uri.parse(persistedUri)
            val loaded =
                try {
                    withContext(Dispatchers.IO) {
                        documentRepository.takePersistablePermission(uri)
                        val content = documentRepository.readText(uri)
                        if (content == null) {
                            null
                        } else {
                            LoadedContent(content, documentRepository.queryDisplayName(uri))
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            if (loaded != null) {
                val tab =
                    newTabState(
                        uri = persistedUri,
                        name = loaded.displayName ?: uri.lastPathSegment ?: app.getString(R.string.document_default_name),
                        text = loaded.text,
                        isSaved = true,
                        savedText = loaded.text,
                        ownsFallback = false,
                    )
                registry[tab.id] = tab
                publishTabs()
                activateTab(tab.id)
                return
            }
            // Grant perdu au démarrage : retomber sur le démo (§0bbe8bc).
            documentRepository.saveUri(null, null)
        }
        val content =
            withContext(Dispatchers.IO) {
                if (documentFile.exists()) documentFile.readText() else ""
            }
        val tab =
            newTabState(
                uri = null,
                name = documentFile.name,
                text = content,
                isSaved = true,
                savedText = content,
                ownsFallback = true,
            )
        registry[tab.id] = tab
        publishTabs()
        activateTab(tab.id)
    }

    /** Arbre SAF mémorisé encore granté → entrée « Parcourir… » proposée. */
    private suspend fun restorePersistedTree() {
        val treeUri =
            withContext(Dispatchers.IO) {
                documentRepository.persistedTreeUri()?.takeIf {
                    documentRepository.hasPersistedGrant(it)
                }
            }
        _persistedTreeUri.value = treeUri
        _treeRestored.value = true
    }

    /**
     * Autosave débouncée 500 ms, unifiée SAF et fallback.
     * Seuls les onglets dirty sont écrits : une bascule ne réécrit pas le
     * document fraîchement rechargé.
     */
    private fun startAutosave() {
        autosaveJob?.cancel()
        @OptIn(FlowPreview::class)
        autosaveJob =
            _value
                .map { it.text }
                .distinctUntilChanged()
                .debounce(500)
                .onEach { content ->
                    val tab = activeTab() ?: return@onEach
                    if (!tab.isSaved) saveCurrent(content, tab)
                    // Session à jour à chaque autosave : un process tué garde
                    // les brouillons (onglets sans fichier) et le buffer actif.
                    persistSession()
                }.launchIn(viewModelScope)
    }

    /**
     * Flush des dernières frappes de l'onglet actif lors de la destruction du
     * ViewModel, puis écriture de la session d'onglets (le debounce de 500 ms
     * peut laisser des écritures non faites si le process est tué avant le
     * timer). Passe par [saveCurrent] comme toutes les sauvegardes.
     */
    override fun onCleared() {
        super.onCleared()
        autosaveJob?.cancel()
        val tab = activeTab()
        val session = buildSession()
        // `viewModelScope` est annulé ici : le flush final survit sur un scope
        // applicatif. Bloquer le main thread avec runBlocking (ancien code)
        // risquait un ANR sur un provider SAF lent.
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            if (tab != null && !tab.isSaved) saveCurrent(_value.value.text, tab)
            session?.let { sessionStore.save(it) }
        }
    }
}
