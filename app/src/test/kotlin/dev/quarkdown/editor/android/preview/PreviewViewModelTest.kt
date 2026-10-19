package dev.quarkdown.editor.android.preview

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.util.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests du ViewModel preview : états Idle/Loading/Content/Error,
 * compilation forcée à la visibilité, debounce à l'édition.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PreviewViewModelTest : QuarkdownTest() {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Alterne temps virtuel (debounce) et attente réelle (compilation IO). */
    private fun waitFor(
        timeoutMs: Long = 30_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            scheduler.advanceTimeBy(50)
            scheduler.runCurrent()
            if (System.currentTimeMillis() > deadline) {
                fail("Condition non atteinte en ${timeoutMs}ms")
            }
            Thread.sleep(10)
        }
    }

    /** Dépôt de réglages isolé avec un debounce pré-écrit (injecté au ViewModel). */
    private suspend fun createRepository(debounceMs: Long): SettingsRepository {
        val file = File(tmp.newFolder(), "settings.preferences_pb")
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.create { file }
        val repository = SettingsRepository(store)
        repository.setPreviewDebounce(debounceMs)
        // Pré-chauffe DataStore : la première lecture touche le disque, les
        // suivantes sont servies depuis le cache (indispensable pour la mesure
        // en temps virtuel ci-dessous).
        repository.previewDebounceMs.first()
        return repository
    }

    @Test
    fun `init - état initial Idle`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)

            assertEquals(PreviewState.Idle, viewModel.state.value)
        }

    @Test
    fun `onVisible - compile immédiatement vers Content`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)

            viewModel.onVisible("# Titre\n\nContenu.")
            waitFor { viewModel.state.value is PreviewState.Content }

            val content = viewModel.state.value as PreviewState.Content
            assertTrue(content.url.startsWith("file://"))
            assertTrue(content.url.endsWith("index.html"))
            assertEquals(1L, content.version)
        }

    @Test
    fun `onTextChanged - ignoré quand la preview est cachée`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)

            viewModel.onTextChanged("# Jamais compilé")
            // Aucune compilation ne démarre : l'état reste Idle même après le debounce.
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()

            assertEquals(PreviewState.Idle, viewModel.state.value)
        }

    @Test
    fun `onTextChanged - recompile après debounce une fois visible`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)
            viewModel.onVisible("# Premier")
            waitFor { viewModel.state.value is PreviewState.Content }

            viewModel.onTextChanged("# Deuxième")
            // Pas de recompilation immédiate : le debounce court encore.
            Thread.sleep(100)
            val duringDebounce = viewModel.state.value as PreviewState.Content
            assertEquals(1L, duringDebounce.version)

            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }
            assertEquals(2L, (viewModel.state.value as PreviewState.Content).version)
        }

    @Test
    fun `onTextChanged - frappe successive ne compile qu'une fois`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)
            viewModel.onVisible("# A")
            waitFor { viewModel.state.value is PreviewState.Content }

            viewModel.onTextChanged("# B")
            viewModel.onTextChanged("# C")
            viewModel.onTextChanged("# D")

            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }
            // Laisse d'éventuelles compilations résiduelles se terminer.
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()
            Thread.sleep(200)
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()

            assertEquals(2L, (viewModel.state.value as PreviewState.Content).version)
        }

    @Test
    fun `onHidden - annule le debounce en attente`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)
            viewModel.onVisible("# Premier")
            waitFor { viewModel.state.value is PreviewState.Content }

            viewModel.onTextChanged("# Caché")
            viewModel.onHidden()
            scheduler.advanceTimeBy(2_000)
            scheduler.runCurrent()

            // La compilation planifiée a été annulée : la version n'a pas bougé.
            assertEquals(1L, (viewModel.state.value as PreviewState.Content).version)
        }

    @Test
    fun `onVisible - recompile de force même si le texte est inchangé`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)
            viewModel.onVisible("# Premier")
            waitFor { viewModel.state.value is PreviewState.Content }
            assertEquals(1L, (viewModel.state.value as PreviewState.Content).version)

            // onVisible force la compilation (force=true) : elle contourne la garde
            // "texte inchangé" et produit une nouvelle version.
            viewModel.onVisible("# Premier")
            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }

            assertEquals(2L, (viewModel.state.value as PreviewState.Content).version)
        }

    @Test
    fun `onVisible - version croît à chaque compilation`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application)
            viewModel.onVisible("# Un")
            waitFor { viewModel.state.value is PreviewState.Content }

            viewModel.onTextChanged("# Deux")
            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }

            viewModel.onTextChanged("# Trois")
            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 3L }

            assertEquals(3L, (viewModel.state.value as PreviewState.Content).version)
        }

    @Test
    fun `onTextChanged - debounce custom du dépôt remplace le défaut`() =
        runTest(dispatcher) {
            val viewModel = PreviewViewModel(application, createRepository(debounceMs = 250L))
            viewModel.onVisible("# Premier")
            waitFor { viewModel.state.value is PreviewState.Content }

            viewModel.onTextChanged("# Deuxième")
            // Laisse la lecture DataStore (IO réelle) terminer avant de mesurer.
            Thread.sleep(50)
            scheduler.runCurrent()

            // Sous le réglage (250 ms) : pas encore de recompilation.
            scheduler.advanceTimeBy(200)
            scheduler.runCurrent()
            assertEquals(1L, (viewModel.state.value as PreviewState.Content).version)

            // Au-delà de 250 ms mais sous le défaut 500 ms : la recompilation part.
            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()
            waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }
        }
}
