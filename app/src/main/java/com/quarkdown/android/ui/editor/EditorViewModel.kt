package com.quarkdown.android.ui.editor

import android.app.Application
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Assets du document de démonstration emballé dans l'APK (chemins relatifs à `documents/`). */
private val DEMO_ASSETS = listOf("demo/demo.qd", "demo/demo.txt", "demo/demo.csv", "demo/demo.bib")

private val demoSeedLock = Any()

/**
 * Installe `assets/demo/demo.qd` (+ fichiers compagnons) comme document par défaut,
 * si aucun document n'existe encore (ou s'il est vide). Les fichiers sont extraits
 * côte à côte dans `filesDir/documents/` pour que les chemins relatifs du demo
 * (`.read`, `.csv`, `.bibliography`) restent valides.
 */
private fun seedDemoIfNeeded(application: Application, documentFile: File) {
    synchronized(demoSeedLock) {
        if (documentFile.exists() && documentFile.length() > 0) return
        val directory = documentFile.parentFile ?: return
        for (assetPath in DEMO_ASSETS) {
            // Le `.qd` devient le document édité ; les compagnons gardent leur
            // nom (le demo les référence par chemin relatif : demo.txt…).
            val target = File(directory, documentFile.name.takeIf { assetPath.endsWith(".qd") }
                ?: assetPath.substringAfterLast('/'))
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

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    val documentFile: File = documentFileOf(application)

    /** Texte + sélection (position curseur UTF-16, utilisée par le LSP). */
    private val _value = MutableStateFlow(TextFieldValue(""))
    val value: StateFlow<TextFieldValue> = _value.asStateFlow()

    /** Texte seul, dérivé de [value] (sauvegarde / usages hors curseur). */
    val text: StateFlow<String> = _value
        .map { it.text }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _isSaved = MutableStateFlow(true)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    init {
        viewModelScope.launch {
            val content = withContext(Dispatchers.IO) {
                if (documentFile.exists()) documentFile.readText() else ""
            }
            _value.value = TextFieldValue(content, selection = TextRange(content.length))

            // La sauvegarde démarre après le chargement pour ne jamais
            // réécrire le fichier avec le texte vide initial.
            @OptIn(FlowPreview::class)
            _value
                .map { it.text }
                .distinctUntilChanged()
                .debounce(500)
                .onEach { save(it) }
                .launchIn(viewModelScope)
        }
    }

    fun onValueChange(newValue: TextFieldValue) {
        _value.value = newValue
        _isSaved.value = false
    }

    fun onTextChange(newText: String) = onValueChange(TextFieldValue(newText))

    private suspend fun save(content: String) {
        withContext(Dispatchers.IO) {
            documentFile.writeText(content)
        }
        _isSaved.value = true
    }
}
