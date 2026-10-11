package com.quarkdown.android.ui.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Tests du ViewModel éditeur : chargement du document, état sauvegarde,
 * écriture débouncée sur disque, seed du document de démonstration.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest {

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

    /** Alterne temps virtuel (debounce) et attente réelle (écritures IO). */
    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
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
    fun `documentFileOf - seed le document de démonstration`() {
        val file = documentFileOf(application)

        assertTrue(file.isFile)
        assertTrue("Le demo emballé n'est pas vide", file.length() > 0)
        // Idempotent : un second appel ne réécrit pas par-dessus.
        val content = file.readText()
        assertEquals(content, documentFileOf(application).readText())
    }

    @Test
    fun `init - charge le contenu du document`() = runTest(dispatcher) {
        val expected = documentFileOf(application).readText()

        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text == expected && expected.isNotEmpty() }

        assertEquals(expected, viewModel.value.value.text)
        // Curseur placé en fin de texte au chargement.
        assertEquals(expected.length, viewModel.value.value.selection.end)
    }

    @Test
    fun `onValueChange - marque non sauvegardé et met à jour le texte`() = runTest(dispatcher) {
        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text.isNotEmpty() }
        waitFor { viewModel.isSaved.value }

        viewModel.onValueChange(TextFieldValue("nouveau texte", selection = TextRange(12)))

        assertEquals("nouveau texte", viewModel.value.value.text)
        assertEquals(12, viewModel.value.value.selection.end)
        assertFalse(viewModel.isSaved.value)
    }

    @Test
    fun `onTextChange - équivalent de onValueChange sans sélection`() = runTest(dispatcher) {
        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text.isNotEmpty() }

        viewModel.onTextChange("paragraphe")

        assertEquals("paragraphe", viewModel.value.value.text)
        assertFalse(viewModel.isSaved.value)
    }

    @Test
    fun `save - écrit le contenu débouncé sur disque`() = runTest(dispatcher) {
        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text.isNotEmpty() }
        // Laisse la sauvegarde initiale du contenu chargé se terminer.
        waitFor { viewModel.isSaved.value }

        viewModel.onTextChange("# Sauvé")

        waitFor { viewModel.isSaved.value }
        waitFor { viewModel.documentFile.readText() == "# Sauvé" }
        assertEquals("# Sauvé", viewModel.documentFile.readText())
    }

    @Test
    fun `save - frappe successive n'écrit que la dernière valeur`() = runTest(dispatcher) {
        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text.isNotEmpty() }
        waitFor { viewModel.isSaved.value }

        viewModel.onTextChange("a")
        viewModel.onTextChange("ab")
        viewModel.onTextChange("abc")

        waitFor { viewModel.isSaved.value }
        waitFor { viewModel.documentFile.readText() == "abc" }
        assertEquals("abc", viewModel.documentFile.readText())
    }

    @Test
    fun `text - flow dérivé reflète la valeur`() = runTest(dispatcher) {
        val viewModel = EditorViewModel(application)
        waitFor { viewModel.value.value.text.isNotEmpty() }

        viewModel.onTextChange("dérivé")

        waitFor { viewModel.text.value == "dérivé" }
        assertEquals("dérivé", viewModel.text.value)
    }
}
