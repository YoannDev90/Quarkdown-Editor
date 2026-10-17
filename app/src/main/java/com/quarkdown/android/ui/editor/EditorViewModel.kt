package com.quarkdown.android.ui.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quarkdown.android.document.DocumentIntentBus
import com.quarkdown.android.document.DocumentRepository
import com.quarkdown.android.document.RecentEntry
import com.quarkdown.android.document.RecentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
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

/** Assets du document de demonstration emballé dans l'APK (chemins relatifs a `documents/`). */
private val DEMO_ASSETS = listOf("demo/demo.qd", "demo/demo.txt", "demo/demo.csv", "demo/demo.bib")

private val demoSeedLock = Any()

/**
 * Installe `assets/demo/demo.qd` (+ fichiers compagnons) comme document par defaut,
 * si aucun document n'existe encore (ou s'il est vide). Les fichiers sont extraits
 * cote a cote dans `filesDir/documents/` pour que les chemins relatifs du demo
 * (`.read`, `.csv`, `.bibliography`) restent valides.
 */
private fun seedDemoIfNeeded(
    application: Application,
    documentFile: File,
) {
    synchronized(demoSeedLock) {
        if (documentFile.exists() && documentFile.length() > 0) return
        val directory = documentFile.parentFile ?: return
        for (assetPath in DEMO_ASSETS) {
            val target =
                File(
                    directory,
                    documentFile.name.takeIf { assetPath.endsWith(".qd") }
                        ?: assetPath.substringAfterLast('/'),
                )
            application.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}

/** Document édité par défaut (partagé avec le LSP pour l'URI du texte). */
internal fun documentFileOf(application: Application): File =
    File(application.filesDir, "documents")
        .apply { mkdirs() }
        .let { File(it, "document.qd") }
        .also { seedDemoIfNeeded(application, it) }

class EditorViewModel(
    application: Application,
) : AndroidViewModel(application) {
    val documentFile: File = documentFileOf(application)

    private val documentRepository = DocumentRepository(application)
    private val recentStore = RecentStore(application)

    /** Texte + sélection (position curseur UTF-16, utilisée par le LSP). */
    private val _value = MutableStateFlow(TextFieldValue(""))
    val value: StateFlow<TextFieldValue> = _value.asStateFlow()

    /** Texte seul, dérivé de [value] (sauvegarde / usages hors curseur). */
    val text: StateFlow<String> =
        _value
            .map { it.text }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _isSaved = MutableStateFlow(true)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    /** URI du document courant en mode SAF (null = fallback démo interne). */
    val currentUri: StateFlow<String?> =
        documentRepository.uriFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var autosaveJob: Job? = null

    /**
     * URI en attente de confirmation quand le document courant a des mods non
     * sauvegardés. L'UI observe ce flux et affiche un dialogue
     * "Enregistrer avant d'ouvrir ?" ; [confirmPendingOpen] charge,
     * [cancelPendingOpen] abandonne.
     */
    private val _pendingUri = MutableStateFlow<String?>(null)
    val pendingUri: StateFlow<String?> = _pendingUri.asStateFlow()

    /** Message d'erreur transitoire (fichier illisible, permission révoquée…). */
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /** Efface le message d'erreur transitoire (appelé par l'UI après affichage). */
    fun consumeLastError() {
        _lastError.value = null
    }

    init {
        viewModelScope.launch {
            val persistedUri = documentRepository.uriFlow.first()
            if (persistedUri != null) {
                loadSafDocument(persistedUri)
            } else {
                loadFallbackDocument()
            }
            startAutosave()
        }

        // Intents VIEW/EDIT (URI). Launch séparé : un collect infini ne doit
        // pas bloquer le collect de sharedText (ACTION_SEND).
        viewModelScope.launch {
            DocumentIntentBus.intents.collect { uriString ->
                openFromUri(Uri.parse(uriString))
                DocumentIntentBus.reset()
            }
        }

        // Intents SEND (texte brut via ACTION_SEND).
        viewModelScope.launch {
            DocumentIntentBus.sharedText.collect { sharedText ->
                onSharedTextReceived(sharedText)
                DocumentIntentBus.reset()
            }
        }
    }

    fun onValueChange(newValue: TextFieldValue) {
        _value.value = newValue
        _isSaved.value = false
    }

    fun onTextChange(newText: String) = onValueChange(TextFieldValue(newText))

    /**
     * Ouvre un document via une URI SAF (content:// ou file://).
     * Prend les permissions persistables, lit le contenu, enregistre dans les récents.
     *
     * Si le document courant a des mods non sauvegardés et que l'URI est différente,
     * l'ouverture est mise en attente dans [pendingUri] (confirmation UI requise).
     */
    fun openFromUri(uri: Uri) {
        // Même URI déjà ouverte : ne pas recharger (préserve les mods non sauvegardés).
        if (currentUri.value == uri.toString()) return

        // URI différente + mods non sauvegardés : demander confirmation via l'UI.
        // La garde couvre aussi le fallback démo (currentUri null) : un buffer
        // dirty y serait écrasé par le chargement sans autre forme de procès.
        if (!_isSaved.value) {
            _pendingUri.value = uri.toString()
            return
        }

        loadUri(uri)
    }

    /** Charge effectivement l'URI (appelé par [openFromUri] ou [confirmPendingOpen]). */
    private fun loadUri(uri: Uri) {
        viewModelScope.launch {
            val content =
                try {
                    withContext(Dispatchers.IO) {
                        documentRepository.takePersistablePermission(uri)
                        val text = documentRepository.readText(uri)
                        if (text == null) {
                            _lastError.value = "Fichier illisible : ${uri.lastPathSegment ?: uri}"
                        }
                        val name = documentRepository.queryDisplayName(uri)
                        documentRepository.saveUri(uri.toString(), name)
                        recentStore.add(
                            RecentEntry(
                                uri = uri.toString(),
                                displayName = name ?: uri.lastPathSegment ?: "Untitled",
                                lastOpened = System.currentTimeMillis(),
                            ),
                        )
                        text ?: ""
                    }
                } catch (_: Exception) {
                    // Permission révoquée / provider absent : signaler sans écraser le buffer.
                    _lastError.value = "Fichier illisible : ${uri.lastPathSegment ?: uri}"
                    return@launch
                }
            _value.value = TextFieldValue(content, selection = TextRange(content.length))
            _isSaved.value = true
        }
    }

    /** Confirme l'ouverture de [pendingUri] (les mods non sauvegardés sont perdus). */
    fun confirmPendingOpen() {
        val uriString = _pendingUri.value ?: return
        _pendingUri.value = null
        loadUri(Uri.parse(uriString))
    }

    /** Abandonne l'ouverture en attente (les mods sont préservés). */
    fun cancelPendingOpen() {
        _pendingUri.value = null
    }

    /**
     * Sauvegarde le contenu actuel dans l'URI SAF courante.
     * No-op si `currentUri` est null. En cas d'échec (permission révoquée),
     * bascule sur le fallback démo.
     */
    fun saveToUri() {
        val uriString = currentUri.value ?: return
        val uri = Uri.parse(uriString)
        viewModelScope.launch {
            saveToUriOrFallback(uri, value.value.text)
        }
    }

    /**
     * Sauvegarde vers une nouvelle URI (issue de `CreateDocument`).
     * Prend la permission, écrit le contenu, enregistre comme URI courante + récent.
     */
    fun saveToNewUri(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    documentRepository.takePersistablePermission(uri)
                    documentRepository.writeText(uri, value.value.text)
                    val name = documentRepository.queryDisplayName(uri)
                    documentRepository.saveUri(uri.toString(), name)
                    recentStore.add(
                        RecentEntry(
                            uri = uri.toString(),
                            displayName = name ?: uri.lastPathSegment ?: "Untitled",
                            lastOpened = System.currentTimeMillis(),
                        ),
                    )
                }
                _isSaved.value = true
            } catch (_: Exception) {
                // Permission refusée / provider absent : le buffer reste dirty,
                // l'URI courante n'est pas remplacée, l'UI affiche l'erreur.
                _lastError.value = "Échec de l'enregistrement : ${uri.lastPathSegment ?: uri}"
            }
        }
    }

    /**
     * Reçoit le texte partagé via ACTION_SEND (pas d'URI).
     * Injecte le texte comme nouveau document démo (autosave interne).
     */
    fun onSharedTextReceived(text: String) {
        viewModelScope.launch {
            documentRepository.saveUri(null, null)
            _value.value = TextFieldValue(text, selection = TextRange(text.length))
            _isSaved.value = false
            // L'autosave existante (mode fallback) écrira sur disque.
        }
    }

    /** Charge un document depuis une URI SAF (appelé au démarrage si une URI persistée existe). */
    private suspend fun loadSafDocument(uriString: String) {
        val uri = Uri.parse(uriString)
        try {
            withContext(Dispatchers.IO) {
                documentRepository.takePersistablePermission(uri)
                val content = documentRepository.readText(uri) ?: ""
                val name = documentRepository.queryDisplayName(uri)
                if (name != null) documentRepository.saveUri(uriString, name)
                _value.value = TextFieldValue(content, selection = TextRange(content.length))
                _isSaved.value = true
            }
        } catch (_: Exception) {
            documentRepository.saveUri(null, null)
            loadFallbackDocument()
        }
    }

    /** Charge le document de démonstration depuis filesDir (comportement historique). */
    private suspend fun loadFallbackDocument() {
        val content =
            withContext(Dispatchers.IO) {
                if (documentFile.exists()) documentFile.readText() else ""
            }
        _value.value = TextFieldValue(content, selection = TextRange(content.length))
    }

    /**
     * Autosave débouncée 500 ms, unifiée SAF et fallback.
     * En mode SAF, écrit sur `currentUri` ; en cas d'échec bascule sur le démo.
     */
    private fun startAutosave() {
        autosaveJob?.cancel()
        @OptIn(FlowPreview::class)
        autosaveJob =
            _value
                .map { it.text }
                .distinctUntilChanged()
                .debounce(500)
                .onEach { saveCurrent(it) }
                .launchIn(viewModelScope)
    }

    private suspend fun saveCurrent(content: String) {
        val uriString = currentUri.value
        if (uriString != null) {
            saveToUriOrFallback(Uri.parse(uriString), content)
        } else {
            saveToFallback(content)
        }
    }

    /** Écrit sur l'URI SAF ; en cas d'échec bascule sur le fichier démo interne. */
    private suspend fun saveToUriOrFallback(
        uri: Uri,
        content: String,
    ) {
        try {
            withContext(Dispatchers.IO) {
                documentRepository.writeText(uri, content)
            }
            _isSaved.value = true
        } catch (_: Exception) {
            // Permission révoquée ou fichier inaccessible — fallback démo.
            // Signalé à l'utilisateur : le buffer est conservé sur l'appareil,
            // mais plus sur le fichier d'origine (URI abandonnée).
            val name = uri.lastPathSegment ?: uri.toString()
            documentRepository.saveUri(null, null)
            saveToFallback(content)
            _lastError.value = "Échec de l'enregistrement : $name — brouillon conservé sur l'appareil"
        }
    }

    private suspend fun saveToFallback(content: String) {
        withContext(Dispatchers.IO) {
            documentFile.writeText(content)
        }
        _isSaved.value = true
    }

    /**
     * Flush synchrone des dernières frappes lors de la destruction du ViewModel.
     * Le debounce autosave (500 ms) peut avoir des écritures non écrites si le
     * process est tué avant le timer — onCleared les force.
     */
    override fun onCleared() {
        super.onCleared()
        if (!_isSaved.value) {
            val content = _value.value.text
            val uriString = currentUri.value
            kotlinx.coroutines.runBlocking {
                if (uriString != null) {
                    saveToUriOrFallback(Uri.parse(uriString), content)
                } else {
                    saveToFallback(content)
                }
            }
        }
    }
}
