package com.quarkdown.android.preview

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Tests du ViewModel preview : états Idle/Loading/Content/Error,
 * compilation forcée à la visibilité, debounce à l'édition.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PreviewViewModelTest {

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
    private fun waitFor(timeoutMs: Long = 30_000, condition: () -> Boolean) {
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

    @Test
    fun `init - état initial Idle`() = runTest(dispatcher) {
        val viewModel = PreviewViewModel(application)

        assertEquals(PreviewState.Idle, viewModel.state.value)
    }

    @Test
    fun `onVisible - compile immédiatement vers Content`() = runTest(dispatcher) {
        val viewModel = PreviewViewModel(application)

        viewModel.onVisible("# Titre\n\nContenu.")
        waitFor { viewModel.state.value is PreviewState.Content }

        val content = viewModel.state.value as PreviewState.Content
        assertTrue(content.url.startsWith("file://"))
        assertTrue(content.url.endsWith("index.html"))
        assertEquals(1L, content.version)
    }

    @Test
    fun `onTextChanged - ignoré quand la preview est cachée`() = runTest(dispatcher) {
        val viewModel = PreviewViewModel(application)

        viewModel.onTextChanged("# Jamais compilé")
        // Aucune compilation ne démarre : l'état reste Idle même après le debounce.
        scheduler.advanceTimeBy(2_000)
        scheduler.runCurrent()

        assertEquals(PreviewState.Idle, viewModel.state.value)
    }

    @Test
    fun `onTextChanged - recompile après debounce une fois visible`() = runTest(dispatcher) {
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
    fun `onTextChanged - frappe successive ne compile qu'une fois`() = runTest(dispatcher) {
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
    fun `onHidden - annule le debounce en attente`() = runTest(dispatcher) {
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
    fun `onVisible - recompile de force même si le texte est inchangé`() = runTest(dispatcher) {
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
    fun `onVisible - version croît à chaque compilation`() = runTest(dispatcher) {
        val viewModel = PreviewViewModel(application)
        viewModel.onVisible("# Un")
        waitFor { viewModel.state.value is PreviewState.Content }

        viewModel.onTextChanged("# Deux")
        waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 2L }

        viewModel.onTextChanged("# Trois")
        waitFor { (viewModel.state.value as? PreviewState.Content)?.version == 3L }

        assertEquals(3L, (viewModel.state.value as PreviewState.Content).version)
    }
}
