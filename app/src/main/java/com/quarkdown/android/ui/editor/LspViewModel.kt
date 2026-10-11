package com.quarkdown.android.ui.editor

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quarkdown.android.lsp.DocInstaller
import com.quarkdown.android.lsp.QdLanguageService
import com.quarkdown.android.lsp.contentText
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Diagnostic

private const val TAG = "QdLspVm"

/** Serveur : sync Full + debounce frappe. */
private const val DID_CHANGE_DEBOUNCE_MS = 300L

private const val REQUEST_TIMEOUT_MS = 3_000L

/** Déclencheurs déclarés par Quarkdown (`.`, `:`, `{`) + `[` du sous-plan. */
private val TRIGGER_CHARS = charArrayOf('.', ':', '{', '[')

/**
 * Une complétion se déclenche quand on vient d'insérer un caractère déclencheur.
 * Retourne le caractère inséré, ou null si l'édition n'est pas un déclencheur.
 */
internal fun insertedTrigger(previous: String?, current: String): Char? {
    if (previous == null || current.length != previous.length + 1) return null
    if (!current.startsWith(previous)) return null
    val inserted = current[previous.length]
    return inserted.takeIf { it in TRIGGER_CHARS }
}

/** Liste de complétion à afficher, ancrée à l'offset curseur de la requête. */
data class CompletionPopup(val items: List<CompletionItem>, val offset: Int)

/** Contenu `textDocument/hover` à afficher, ancré à l'offset curseur de la requête. */
data class HoverPopup(val content: String, val offset: Int)

/**
 * Orchestre le LSP embarqué : ouverture du document, `didChange` debouncé,
 * requêtes completion/hover et état des diagnostics.
 */
@OptIn(FlowPreview::class)
class LspViewModel(private val application: Application) : AndroidViewModel(application) {

    private val documentFile: File = documentFileOf(application)
    private val documentUri: String = Uri.fromFile(documentFile).toString()

    private val executor = QdLanguageService.createExecutor()
    private var service: QdLanguageService? = null
    private var lastPushedText: String? = null
    private var latestValue: TextFieldValue? = null

    /** Éditeur → pipeline débouncé (buffer 1 : on ne garde que la dernière valeur). */
    private val edits = MutableSharedFlow<TextFieldValue>(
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

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val svc = runCatching { startService() }.getOrElse { error ->
                Log.e(TAG, "LSP indisponible", error)
                _notice.value = "LSP indisponible : ${error.message ?: error.javaClass.simpleName}"
                return@launch
            }
            service = svc
            _ready.value = true

            viewModelScope.launch { svc.notices.collect { _notice.value = it.message } }
            viewModelScope.launch {
                svc.diagnostics.collect { byUri -> _diagnostics.value = byUri[svc.documentUri].orEmpty() }
            }

            // Frappe éventuelle pendant l'initialisation (extraction des docs + initialize).
            latestValue?.let { handleChange(svc, it) }

            edits.debounce(DID_CHANGE_DEBOUNCE_MS).collect { value -> handleChange(svc, value) }
        }
    }

    private suspend fun startService(): QdLanguageService {
        val quarkdownDirectory = withContext(Dispatchers.IO) { DocInstaller.install(application) }
        val svc = QdLanguageService(quarkdownDirectory, executor, documentUri)
        svc.initialize()
        return svc
    }

    /** Appelé à chaque frappe / mouvement de curseur de l'éditeur. */
    fun onValueChanged(value: TextFieldValue) {
        latestValue = value
        edits.tryEmit(value)
    }

    /** Long-press sur l'éditeur : `textDocument/hover` à la position du curseur. */
    fun requestHover(value: TextFieldValue) {
        val svc = service ?: return
        viewModelScope.launch(Dispatchers.IO) {
            push(svc, value.text)
            val position = QdLanguageService.positionAt(value.text, value.selection.end)
            val content = runCatching {
                svc.hover(position.line, position.character)
                    .get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .contentText()
            }.getOrElse {
                if (it !is CancellationException) Log.d(TAG, "hover échoué", it)
                null
            }
            _hover.value = content?.let { HoverPopup(it, value.selection.end) }
        }
    }

    fun dismissCompletions() {
        _completions.value = null
    }

    fun dismissHover() {
        _hover.value = null
    }

    fun clearNotice() {
        _notice.value = null
    }

    private suspend fun handleChange(svc: QdLanguageService, value: TextFieldValue) {
        val text = value.text
        val previous = lastPushedText
        if (previous == text) return // seule la sélection a bougé
        if (!push(svc, text)) return

        val refresh = insertedTrigger(previous, text) != null || _completions.value != null
        if (refresh) requestCompletion(svc, value)
    }

    private suspend fun push(svc: QdLanguageService, text: String): Boolean {
        if (lastPushedText == text) return true
        return runCatching {
            svc.didChange(text) // 1er appel → didOpen côté serveur
            lastPushedText = text
            true
        }.getOrElse {
            Log.w(TAG, "didChange LSP échoué", it)
            false
        }
    }

    private suspend fun requestCompletion(svc: QdLanguageService, value: TextFieldValue) {
        val position = QdLanguageService.positionAt(value.text, value.selection.end)
        val items = runCatching {
            svc.completion(position.line, position.character)
                .get(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrElse {
            if (it !is CancellationException) Log.d(TAG, "completion échouée", it)
            null
        }
        _completions.value = items?.takeIf { it.isNotEmpty() }?.let { CompletionPopup(it, value.selection.end) }
    }

    override fun onCleared() {
        val svc = service
        // shutdown() peut attendre le serveur : jamais sur le thread principal.
        Thread {
            if (svc != null) svc.shutdown() else executor.shutdownNow()
        }.start()
        super.onCleared()
    }
}
