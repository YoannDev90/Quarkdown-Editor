package dev.quarkdown.editor.android.preview

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.compiler.QdCompilationException
import dev.quarkdown.editor.android.compiler.QdCompiler
import dev.quarkdown.editor.android.util.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

/**
 * État de la preview compilée.
 */
sealed interface PreviewState {
    /** Aucune compilation demandée pour l'instant. */
    data object Idle : PreviewState

    /** Compilation en cours. */
    data object Loading : PreviewState

    /** Contenu compilé, à charger dans la WebView. [version] change à chaque compilation. */
    data class Content(
        val url: String,
        val version: Long,
        val htmlFile: File,
    ) : PreviewState

    /** Échec de la compilation, avec message utilisateur. */
    data class Error(
        val message: String,
    ) : PreviewState
}

/**
 * Pilote la compilation de la preview : debounce à l'édition, annulation de la compilation
 * en cours avant chaque relance, état exposé à l'UI.
 *
 * Le constructeur interne permet d'injecter un [SettingsRepository] de test
 * (debounce personnalisé vérifiable sans singleton applicatif).
 */
class PreviewViewModel internal constructor(
    application: Application,
    private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application,
        SettingsRepository.getInstance(application),
    )

    private val compiler = QdCompiler(application)

    /** Dossier de sortie isolé par instance de ViewModel. */
    private val outDir = File(application.cacheDir, "preview/${UUID.randomUUID()}")

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    /** Sérialise les compilations : une seule à la fois, les suivantes patientent. */
    private val compileMutex = Mutex()

    /** Incrémenté à chaque compilation : invalide les résultats des compilations obsolètes. */
    private var generation = 0L

    private var lastCompiledText: String? = null

    private var debounceJob: Job? = null
    private var compileJob: Job? = null

    /** La preview n'est compilée que lorsqu'elle est visible. */
    private var visible = false

    init {
        viewModelScope.launch(Dispatchers.IO) { clearForeignPreviewDirs() }
    }

    /**
     * Appelé quand l'aperçu devient visible : compile immédiatement le texte courant.
     */
    fun onVisible(currentText: String) {
        visible = true
        debounceJob?.cancel()
        startCompile(currentText, force = true)
    }

    /**
     * Appelé quand l'aperçu quitte l'écran : plus aucune compilation planifiée.
     */
    fun onHidden() {
        visible = false
        debounceJob?.cancel()
    }

    /**
     * Appelé à chaque changement de texte : compile avec debounce si la preview est visible.
     * Le délai est relu à chaque frappe pour suivre les réglages en cours.
     */
    fun onTextChanged(text: String) {
        if (!visible) return
        debounceJob?.cancel()
        debounceJob =
            viewModelScope.launch {
                delay(settingsRepository.previewDebounceMs.first())
                startCompile(text, force = false)
            }
    }

    private fun startCompile(
        text: String,
        force: Boolean,
    ) {
        // Annule la compilation en cours avant de relancer.
        compileJob?.cancel()
        compileJob = viewModelScope.launch { compile(text, force) }
    }

    private suspend fun compile(
        text: String,
        force: Boolean,
    ) {
        if (!force && text == lastCompiledText && _state.value is PreviewState.Content) return

        val current = ++generation
        // Ne repasse par Loading que si rien n'est déjà affiché : pendant une
        // recompilation, l'ancien contenu reste visible (pas de flash du spinner).
        if (_state.value !is PreviewState.Content) {
            _state.value = PreviewState.Loading
        }

        compileMutex.withLock {
            // Une compilation annulée abandonne ici, avant d'écrire un résultat périmé.
            currentCoroutineContext().ensureActive()
            try {
                val html = compiler.compileToHtml(text, outDir)
                if (current != generation) return
                lastCompiledText = text
                _state.value = PreviewState.Content("file://${html.absolutePath}", current, html)
            } catch (e: CancellationException) {
                throw e
            } catch (e: QdCompilationException) {
                if (current == generation) {
                    lastCompiledText = null
                    _state.value = PreviewState.Error(e.userMessage)
                }
            } catch (e: Throwable) {
                if (current == generation) {
                    lastCompiledText = null
                    _state.value =
                        PreviewState.Error(
                            getApplication<Application>().getString(
                                R.string.error_compilation_failed,
                                e.message ?: e,
                            ),
                        )
                }
            }
        }
    }

    private fun clearForeignPreviewDirs() {
        val previewRoot = outDir.parentFile ?: return
        previewRoot.listFiles()?.forEach { dir ->
            if (dir.name != outDir.name) dir.deleteRecursively()
        }
    }
}
