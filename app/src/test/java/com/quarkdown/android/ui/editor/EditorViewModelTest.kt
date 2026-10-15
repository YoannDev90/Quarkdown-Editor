package com.quarkdown.android.ui.editor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.datastore.preferences.core.edit
import com.quarkdown.android.document.DocumentIntentBus
import com.quarkdown.android.document.documentDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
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
    /** Timeout 60 s par test : isole le test qui pend (§6 bis). */
    @Rule
    @JvmField
    val globalTimeout: Timeout = Timeout.seconds(60)

    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        // Vider le DataStore partagé pour isoler les tests SAF.
        kotlinx.coroutines.runBlocking {
            application.documentDataStore.edit { it.clear() }
        }
    }

    @After
    fun tearDown() {
        // Les tests de bus laissent des VMs léchées dont les coroutines finissent
        // en IO réel : intercaler sommeil et avance du scheduler pour que ces
        // reprises s'exécutent avant le test suivant, sinon le DataStore du
        // test suivant se bloque (et resetMain racait avec Main).
        repeat(5) {
            Thread.sleep(100)
            scheduler.advanceUntilIdle()
        }
    }

    companion object {
        private val scheduler = TestCoroutineScheduler()
        private val dispatcher = StandardTestDispatcher(scheduler)

        // setMain/resetMain UNE fois par classe : un set/reset par test racait
        // avec les VMs léchées qui reprennent encore sur Dispatchers.Main.
        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            Dispatchers.setMain(dispatcher)
        }

        @JvmStatic
        @AfterClass
        fun tearDownClass() {
            repeat(5) {
                Thread.sleep(100)
                scheduler.advanceUntilIdle()
            }
            Dispatchers.resetMain()
        }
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

    // ── §6 : tests manquants ────────────────────────────────────────────────

    @Test
    fun `DocumentIntentBus - offer intents collecte par le ViewModel`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "bus.qd")
            external.writeText("# Via bus")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            DocumentIntentBus.offer(Uri.fromFile(external).toString())

            waitFor { viewModel.value.value.text == "# Via bus" }
            assertEquals("# Via bus", viewModel.value.value.text)
        }

    @Test
    fun `DocumentIntentBus - offerSharedText injecte dans l editeur`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            DocumentIntentBus.offerSharedText("Texte via bus")

            waitFor { viewModel.value.value.text == "Texte via bus" }
            assertEquals("Texte via bus", viewModel.value.value.text)
        }

    @Test
    fun `DocumentIntentBus - reset vide les replays`() =
        runTest(dispatcher) {
            DocumentIntentBus.offer("uri://test")
            DocumentIntentBus.offerSharedText("texte")
            DocumentIntentBus.reset()

            // Après reset, un nouvel offer seul ne réémet pas l'ancien.
            val intentsSeen = mutableListOf<String>()
            val textsSeen = mutableListOf<String>()
            val job1 = launch { DocumentIntentBus.intents.collect { intentsSeen.add(it) } }
            val job2 = launch { DocumentIntentBus.sharedText.collect { textsSeen.add(it) } }
            scheduler.advanceTimeBy(50)
            scheduler.runCurrent()

            assertTrue("Les replays doivent être vides après reset", intentsSeen.isEmpty())
            assertTrue("Les replays doivent être vides après reset", textsSeen.isEmpty())
            job1.cancel()
            job2.cancel()
        }

    @Test
    fun `autosave URI - isSaved passe false apres edit puis true apres debounce`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "autosave.qd")
            external.writeText("original")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(external))
            waitFor { viewModel.value.value.text == "original" && viewModel.isSaved.value }

            viewModel.onTextChange("modifié")
            assertFalse("Après edit, isSaved doit être false", viewModel.isSaved.value)

            // L'autosave débouncée (500 ms) doit écrire et remettre isSaved à true.
            waitFor(timeoutMs = 15_000) { viewModel.isSaved.value }
            waitFor(timeoutMs = 15_000) { external.readText() == "modifié" }
            assertEquals("modifié", external.readText())
        }

    @Test
    fun `pendingUri - URI differente avec mods non sauvegarde met en attente`() =
        runTest(dispatcher) {
            val fileA = File(application.cacheDir, "a.qd")
            fileA.writeText("A")
            val fileB = File(application.cacheDir, "b.qd")
            fileB.writeText("B")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(fileA))
            waitFor { viewModel.value.value.text == "A" && viewModel.isSaved.value }

            // Modifier sans sauvegarder.
            viewModel.onTextChange("A modifié")
            assertFalse(viewModel.isSaved.value)

            // Ouvrir une URI différente : doit mettre en attente, pas écraser.
            viewModel.openFromUri(Uri.fromFile(fileB))

            // Le contenu n'a PAS changé.
            assertEquals("A modifié", viewModel.value.value.text)
            // Mais pendingUri est renseigné.
            assertEquals(Uri.fromFile(fileB).toString(), viewModel.pendingUri.value)

            // Annuler : le contenu est préservé.
            viewModel.cancelPendingOpen()
            assertEquals(null, viewModel.pendingUri.value)
            assertEquals("A modifié", viewModel.value.value.text)
        }

    @Test
    fun `lastError - fichier illisible signale une erreur`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            // URI file:// vers un fichier inexistant → readText retourne null.
            val missing = Uri.fromFile(File(application.cacheDir, "inexistant.qd"))
            viewModel.openFromUri(missing)

            waitFor { viewModel.lastError.value != null }
            assertTrue(viewModel.lastError.value!!.contains("illisible"))
        }
}
