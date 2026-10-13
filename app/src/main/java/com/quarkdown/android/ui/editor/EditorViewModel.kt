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
            // Le `.qd` devient le document édité ; les compagnons gardent leur
            // nom (le demo les référence par chemin relatif : demo.txt…).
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

    private var autosaveJob: Job? = null

    init {
        viewModelScope.launch {
            // Charger depuis l'URI persistée (SAF) si présente, sinon fallback démo.
            val persistedUri = documentRepository.uriFlow.first()
            if (persistedUri != null) {
                loadSafDocument(persistedUri)
            } else {
                loadFallbackDocument()
                startFallbackAutosave()
            }

            // Écouter les intents VIEW/EDIT/SEND émis par MainActivity.
            DocumentIntentBus.intents.collect { uriString ->
                openFromUri(Uri.parse(uriString))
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
     * Annule l'autosave fallback si elle était active.
     */
    fun openFromUri(uri: Uri) {
        // Évite de recharger si c'est déjà le document courant et qu'il est sauvegardé.
        if (currentUri.value == uri.toString() && _isSaved.value) return

        viewModelScope.launch {
            stopFallbackAutosave()
            val content =
                withContext(Dispatchers.IO) {
                    documentRepository.takePersistablePermission(uri)
                    val text = documentRepository.readText(uri) ?: ""
                    val name = documentRepository.queryDisplayName(uri)
                    documentRepository.saveUri(uri.toString(), name)
                    recentStore.add(
                        RecentEntry(
                            uri = uri.toString(),
                            displayName = name ?: uri.lastPathSegment ?: "Untitled",
                            lastOpened = System.currentTimeMillis(),
                        ),
                    )
                    text
                }
            _value.value = TextFieldValue(content, selection = TextRange(content.length))
            _isSaved.value = true
        }
    }

    /**
     * Sauvegarde le contenu actuel dans l'URI SAF courante.
     * No-op si `currentUri` est null (mode fallback — l'autosave s'en charge).
     */
    fun saveToUri() {
        val uriString = currentUri.value ?: return
        val uri = Uri.parse(uriString)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                documentRepository.writeText(uri, value.value.text)
            }
            _isSaved.value = true
        }
    }

    /**
     * Sauvegarde vers une nouvelle URI (issue de `CreateDocument`).
     * Prend la permission, écrit le contenu, enregistre comme URI courante + récent.
     */
    fun saveToNewUri(uri: Uri) {
        viewModelScope.launch {
            stopFallbackAutosave()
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
            // Permission révoquée ou fichier supprimé — revenir au fallback démo.
            documentRepository.saveUri(null, null)
            loadFallbackDocument()
            startFallbackAutosave()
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

    /** Démarre l'autosave débouncée 500 ms sur le fichier fallback interne. */
    private fun startFallbackAutosave() {
        @OptIn(FlowPreview::class)
        autosaveJob =
            _value
                .map { it.text }
                .distinctUntilChanged()
                .debounce(500)
                .onEach { saveToFallback(it) }
                .launchIn(viewModelScope)
    }

    private fun stopFallbackAutosave() {
        autosaveJob?.cancel()
        autosaveJob = null
    }

    private suspend fun saveToFallback(content: String) {
        withContext(Dispatchers.IO) {
            documentFile.writeText(content)
        }
        _isSaved.value = true
    }
}
