package dev.quarkdown.editor.android.ui.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.document.DocumentRepository
import dev.quarkdown.editor.android.document.documentDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.eclipse.lsp4j.Position
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests du suivi SAF par le LSP (plan4 §1-§3) :
 * - l'URI du document courant (`DocumentRepository.uriFlow`) pilote le
 *   `didClose`/réouverture du serveur ;
 * - un switch invalide `latestValue` (chargements programmatiques n'intersectent
 *   pas `onValueChanged`) et `goToDefinition` relit le texte depuis le disque.
 */
@RunWith(RobolectricTestRunner::class)
class LspDocumentSwitchTest : QuarkdownTest() {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)

    private val application: Application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        // Isole le DataStore partagé (`document_prefs`).
        kotlinx.coroutines.runBlocking {
            application.documentDataStore.edit { it.clear() }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Alterne temps virtuel et attente réelle (init LSP sur threads IO). */
    private fun waitFor(
        timeoutMs: Long = 20_000,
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

    private val fallbackUri: String
        get() = Uri.fromFile(documentFileOf(application)).toString()

    /** Document cible : lien vers un titre à id personnalisé (ligne 4). */
    private fun writeOtherDocument(): String {
        val other = File(application.filesDir, "switch-doc.qd")
        // Le titre 0 a un slug distinct ("titre") pour ne pas matcher "#cible".
        other.writeText("# Titre\n\n[lien](#cible)\n\n## Cible {#cible}\n")
        return Uri.fromFile(other).toString()
    }

    @Test
    fun `switch - uri suivie et definition lue depuis le disque`() =
        runTest(dispatcher) {
            val repository = DocumentRepository(application)
            val otherUri = writeOtherDocument()

            val viewModel = LspViewModel(application)
            waitFor { viewModel.ready.value }
            assertEquals(fallbackUri, viewModel.documentUri.value)

            repository.saveUri(otherUri, "switch-doc.qd")
            waitFor { viewModel.documentUri.value == otherUri }

            // latestValue jamais alimenté (pas d'onValueChanged) : le texte vient
            // du disque du nouveau document — `](#cible)` → titre `{#cible}`.
            val locations = viewModel.goToDefinition(Position(2, 9))
            assertEquals(1, locations.size)
            assertEquals(4, locations[0].range.start.line)
            assertEquals(otherUri, locations[0].uri)
        }

    @Test
    fun `switch - invalide latestValue stale`() =
        runTest(dispatcher) {
            val repository = DocumentRepository(application)
            val otherUri = writeOtherDocument()

            val viewModel = LspViewModel(application)
            waitFor { viewModel.ready.value }

            // État édition « stale » : texte d'un ancien document en mémoire.
            viewModel.onValueChanged(TextFieldValue("ancien texte stale", TextRange(18)))

            repository.saveUri(otherUri, "switch-doc.qd")
            waitFor { viewModel.documentUri.value == otherUri }

            // Le switch a invalidé latestValue → goToDefinition relit le disque.
            val locations = viewModel.goToDefinition(Position(2, 9))
            assertEquals(1, locations.size)
            assertEquals(4, locations[0].range.start.line)
            assertEquals(otherUri, locations[0].uri)
        }
}
