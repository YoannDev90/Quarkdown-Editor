package com.quarkdown.android.ui.editor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.datastore.preferences.core.edit
import com.quarkdown.android.document.documentDataStore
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
import java.io.File

/**
 * Tests du ViewModel éditeur : chargement du document, état sauvegarde,
 * écriture débouncée sur disque, seed du document de démonstration,
 * ouverture/sauvegarde SAF, texte partagé.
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
        // Vider le DataStore partagé pour isoler les tests SAF.
        kotlinx.coroutines.runBlocking {
            application.documentDataStore.edit { it.clear() }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Alterne temps virtuel (debounce) et attente réelle (écritures IO). */
    private fun waitFor(
        timeoutMs: Long = 10_000,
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
    fun `init - charge le contenu du document`() =
        runTest(dispatcher) {
            val expected = documentFileOf(application).readText()

            val viewModel = EditorViewModel(application)
            waitFor { viewModel.value.value.text == expected && expected.isNotEmpty() }

            assertEquals(expected, viewModel.value.value.text)
            // Curseur placé en fin de texte au chargement.
            assertEquals(expected.length, viewModel.value.value.selection.end)
        }

    @Test
    fun `onValueChange - marque non sauvegardé et met à jour le texte`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            waitFor { viewModel.isSaved.value }

            viewModel.onValueChange(TextFieldValue("nouveau texte", selection = TextRange(12)))

            assertEquals("nouveau texte", viewModel.value.value.text)
            assertEquals(12, viewModel.value.value.selection.end)
            assertFalse(viewModel.isSaved.value)
        }

    @Test
    fun `onTextChange - équivalent de onValueChange sans sélection`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.onTextChange("paragraphe")

            assertEquals("paragraphe", viewModel.value.value.text)
            assertFalse(viewModel.isSaved.value)
        }

    @Test
    fun `save - écrit le contenu débouncé sur disque`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            // Laisse la sauvegarde initiale du contenu chargé se terminer.
            waitFor { viewModel.isSaved.value }

            viewModel.onTextChange("# Sauvé")

            waitFor { viewModel.isSaved.value }
            waitFor { viewModel.documentFile.readText() == "# Sauvé" }
            assertEquals("# Sauvé", viewModel.documentFile.readText())
        }

    @Test
    fun `save - frappe successive n'écrit que la dernière valeur`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            waitFor { viewModel.isSaved.value }

            viewModel.onTextChange("a")
            viewModel.onTextChange("ab")
            viewModel.onTextChange("abc")

            waitFor { viewModel.isSaved.value }
            waitFor { viewModel.documentFile.readText() == "abc" }
            assertEquals("abc", viewModel.documentFile.readText())
        }

    @Test
    fun `text - flow dérivé reflète la valeur`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.onTextChange("dérivé")

            waitFor { viewModel.text.value == "dérivé" }
            assertEquals("dérivé", viewModel.text.value)
        }

    // ── SAF : openFromUri / saveToUri / shared text ──────────────────────────

    @Test
    fun `openFromUri - charge un fichier file URI et met a jour currentUri`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "external.qd")
            external.writeText("# Externe")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(external))

            waitFor { viewModel.value.value.text == "# Externe" }
            assertEquals("# Externe", viewModel.value.value.text)
            assertEquals(Uri.fromFile(external).toString(), viewModel.currentUri.value)
            assertTrue(viewModel.isSaved.value)
        }

    @Test
    fun `openFromUri - meme URI deux fois ne recharge pas`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "same.qd")
            external.writeText("v1")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(external))
            waitFor { viewModel.value.value.text == "v1" }

            // Modification non sauvegardée.
            viewModel.onTextChange("modifié")
            assertFalse(viewModel.isSaved.value)

            // Ré-ouvrir la même URI ne doit pas écraser la modification.
            viewModel.openFromUri(Uri.fromFile(external))
            // Laisse un tour de dispatcher pour qu'un éventuel rechargement se produise.
            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()

            assertEquals("modifié", viewModel.value.value.text)
        }

    @Test
    fun `saveToUri - ecrit le contenu sur le fichier externe`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "save.qd")
            external.writeText("original")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(external))
            waitFor { viewModel.value.value.text == "original" }

            viewModel.onTextChange("# Sauvé SAF")
            viewModel.saveToUri()

            waitFor(timeoutMs = 15_000) { external.readText() == "# Sauvé SAF" }
            assertEquals("# Sauvé SAF", external.readText())
        }

    @Test
    fun `onSharedTextReceived - injecte le texte et marque non sauvegarde`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.onSharedTextReceived("Texte partagé")

            // onSharedTextReceived lance une coroutine : attendre la prise en compte.
            waitFor { viewModel.value.value.text == "Texte partagé" }
            assertEquals("Texte partagé", viewModel.value.value.text)
            assertFalse(viewModel.isSaved.value)
            // En mode démo, l'autosave débouncée écrira sur disque.
            waitFor { viewModel.isSaved.value }
            waitFor { viewModel.documentFile.readText() == "Texte partagé" }
        }
}
