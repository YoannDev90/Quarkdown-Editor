package dev.quarkdown.editor.android.ui.editor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.document.documentDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests des onglets du ViewModel éditeur (plan 6 §1-§4) : bascules avec
 * préservation des buffers, flush dirty avant fermeture, plafond de 8,
 * `savedText` / `loadGeneration`, brouillon virtuel sans fichier.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorTabsTest : QuarkdownTest() {
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        // Voir EditorViewModelTest : un edit orphelin du test précédent peut
        // encore détenir son mutex — le clear serait alors abandonné
        // silencieusement et l'URI de son onglet restaurerait son fichier au
        // démarrage du VM suivant. On draine puis on vide, jusqu'à état vide.
        repeat(DATASTORE_CLEAR_ATTEMPTS) {
            drainLeftoverDataStoreWrites()
            if (clearDataStore()) return
        }
        fail("Le DataStore n'a pas pu être vidé après $DATASTORE_CLEAR_ATTEMPTS tentatives")
    }

    /**
     * Voir EditorViewModelTest : le clear part sur un thread séparé pendant
     * que ce thread avance le scheduler, faute de quoi `runBlocking` ici
     * empêcherait la reprise de l'edit orphelin et on attendrait le timeout.
     *
     * @return vrai si le DataStore est réellement vide à la sortie
     */
    private fun clearDataStore(): Boolean {
        var emptied = false
        val worker =
            Thread(
                {
                    kotlinx.coroutines.runBlocking {
                        withTimeoutOrNull(DATASTORE_CLEAR_TIMEOUT_MS) {
                            application.documentDataStore.edit { it.clear() }
                            emptied =
                                application.documentDataStore.data
                                    .first()
                                    .asMap()
                                    .isEmpty()
                        }
                    }
                },
                "clear-documentDataStore",
            ).apply { isDaemon = true }
        worker.start()
        val deadline = System.currentTimeMillis() + DATASTORE_CLEAR_TIMEOUT_MS
        while (worker.isAlive && System.currentTimeMillis() < deadline) {
            scheduler.advanceUntilIdle()
            Thread.sleep(10)
        }
        worker.join(1_000L)
        return emptied
    }

    /**
     * Voir EditorViewModelTest : un `edit` DataStore orphelin du test
     * précédent garde son mutex tant que le scheduler Main n'est pas débloqué ;
     * sans drainage, le `edit` ci-dessus attend le kill 30 s (§6 bis).
     */
    private fun drainLeftoverDataStoreWrites() {
        repeat(3) {
            scheduler.advanceUntilIdle()
            Thread.sleep(100)
            scheduler.advanceUntilIdle()
        }
    }

    @After
    fun tearDown() {
        // Voir EditorViewModelTest : sommeil + avance du scheduler pour que
        // les coroutines laissées en IO réel terminent avant le test suivant.
        repeat(5) {
            Thread.sleep(100)
            scheduler.advanceUntilIdle()
        }
    }

    companion object {
        private val scheduler = TestCoroutineScheduler()
        private val dispatcher = StandardTestDispatcher(scheduler)

        /** Garde-fou : ne jamais bloquer 5 s si un mutex DataStore est orphelin. */
        private const val DATASTORE_CLEAR_TIMEOUT_MS = 5_000L

        /** Tentatives drain+clear : un clear peut être abandonné par le timeout. */
        private const val DATASTORE_CLEAR_ATTEMPTS = 3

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

    private fun newViewModel(): EditorViewModel {
        val viewModel = EditorViewModel(application)
        waitFor {
            viewModel.value.value.text
                .isNotEmpty()
        }
        waitFor { viewModel.isSaved.value }
        return viewModel
    }

    @Test
    fun `switchTab - conserve les buffers de chaque onglet et flush le dirty`() =
        runTest(dispatcher) {
            val fileA = File(application.cacheDir, "tab-a.qd")
            fileA.writeText("A")
            val fileB = File(application.cacheDir, "tab-b.qd")
            fileB.writeText("B")

            val viewModel = newViewModel()
            viewModel.openFromUri(Uri.fromFile(fileA))
            waitFor { viewModel.value.value.text == "A" && viewModel.isSaved.value }
            val idA = viewModel.activeTabId.value!!

            viewModel.onTextChange("A modifié")
            assertFalse(viewModel.isSaved.value)

            // Ouvrir B bascule d'onglet : le dirty de A est flushé sur son fichier.
            viewModel.openFromUri(Uri.fromFile(fileB))
            waitFor { viewModel.value.value.text == "B" }
            waitFor { fileA.readText() == "A modifié" }
            assertEquals(3, viewModel.tabs.value.size)

            // Retour à A : buffer en mémoire, pas de relecture disque.
            viewModel.switchTab(idA)
            waitFor { viewModel.value.value.text == "A modifié" && viewModel.activeTabId.value == idA }
            assertEquals("A modifié", viewModel.value.value.text)
            assertEquals("A modifié", viewModel.savedText.value)
            assertTrue(viewModel.isSaved.value)

            // B n'a pas été perdu non plus.
            val tabB = viewModel.tabs.value.first { it.uri == Uri.fromFile(fileB).toString() }
            viewModel.switchTab(tabB.id)
            waitFor { viewModel.value.value.text == "B" }
        }

    @Test
    fun `closeTab - fermer l actif flush et bascule sur le voisin`() =
        runTest(dispatcher) {
            val fileA = File(application.cacheDir, "close-a.qd")
            fileA.writeText("A")
            val fileB = File(application.cacheDir, "close-b.qd")
            fileB.writeText("B")

            val viewModel = newViewModel()
            viewModel.openFromUri(Uri.fromFile(fileA))
            waitFor { viewModel.value.value.text == "A" && viewModel.isSaved.value }
            viewModel.openFromUri(Uri.fromFile(fileB))
            waitFor { viewModel.value.value.text == "B" && viewModel.isSaved.value }

            val idA =
                viewModel.tabs.value
                    .first { it.uri == Uri.fromFile(fileA).toString() }
                    .id
            val idB = viewModel.activeTabId.value!!
            viewModel.onTextChange("B modifié")

            viewModel.closeTab(idB)

            // Il reste le démo + A : la fermeture bascule sur le voisin A.
            waitFor { viewModel.tabs.value.size == 2 }
            assertEquals(idA, viewModel.activeTabId.value)
            waitFor { fileB.readText() == "B modifié" }
            assertEquals("B modifié", fileB.readText())
            waitFor { viewModel.value.value.text == "A" }
            assertNull(viewModel.lastError.value)
        }

    @Test
    fun `closeTab - dernier onglet refermé ouvre un onglet vierge`() =
        runTest(dispatcher) {
            val viewModel = newViewModel()
            val id0 = viewModel.activeTabId.value!!

            viewModel.closeTab(id0)

            waitFor { viewModel.tabs.value.size == 1 && viewModel.activeTabId.value != id0 }
            val fresh = viewModel.tabs.value.single()
            assertEquals("Sans titre", fresh.name)
            assertNull(fresh.uri)
            assertEquals("", viewModel.value.value.text)
            assertTrue(viewModel.isSaved.value)
            assertNull(viewModel.savedText.value)
        }

    @Test
    fun `newTab - plafond de 8 onglets refuse et signale lastError`() =
        runTest(dispatcher) {
            val viewModel = newViewModel()

            repeat(7) { viewModel.newTab() }
            waitFor { viewModel.tabs.value.size == 8 }

            viewModel.newTab()
            waitFor { viewModel.lastError.value != null }
            assertEquals("Trop d'onglets ouverts", viewModel.lastError.value)
            assertEquals(8, viewModel.tabs.value.size)

            // L'ouverture de fichier est refusée au-delà du plafond aussi.
            val beyond = File(application.cacheDir, "beyond-cap.qd")
            beyond.writeText("au-delà")
            viewModel.consumeLastError()
            viewModel.openFromUri(Uri.fromFile(beyond))
            waitFor { viewModel.lastError.value != null }
            assertEquals("Trop d'onglets ouverts", viewModel.lastError.value)
            assertEquals(8, viewModel.tabs.value.size)
        }

    @Test
    fun `savedText - suit le dernier load ou save de l onglet actif`() =
        runTest(dispatcher) {
            val viewModel = newViewModel()
            assertEquals(viewModel.value.value.text, viewModel.savedText.value)

            viewModel.onValueChange(TextFieldValue("# Édité", selection = TextRange(8)))
            assertFalse(viewModel.isSaved.value)
            waitFor { viewModel.isSaved.value }
            assertEquals("# Édité", viewModel.savedText.value)

            // Un onglet vierge n'a encore rien de sauvegardé.
            viewModel.newTab()
            waitFor { viewModel.savedText.value == null }
            assertNull(viewModel.savedText.value)
        }

    @Test
    fun `onValueChange - deplacer le curseur ne salit pas l onglet`() =
        runTest(dispatcher) {
            val viewModel = newViewModel()
            val loaded = viewModel.value.value

            // La navigation LSP (definition, symbole) ne change que la sélection :
            // l'onglet doit rester propre et aucun brouillon ne doit être créé.
            viewModel.onValueChange(loaded.copy(selection = TextRange(0)))

            assertTrue(viewModel.isSaved.value)
            assertTrue(viewModel.tabs.value.single().isSaved)
            assertEquals(loaded.text, viewModel.value.value.text)
        }

    @Test
    fun `loadGeneration - incremente a chaque bascule et ouverture`() =
        runTest(dispatcher) {
            val file = File(application.cacheDir, "generation.qd")
            file.writeText("# Gen")

            val viewModel = newViewModel()
            val initial = viewModel.loadGeneration.value

            viewModel.newTab()
            waitFor { viewModel.loadGeneration.value > initial }
            val afterNew = viewModel.loadGeneration.value

            viewModel.openFromUri(Uri.fromFile(file))
            waitFor { viewModel.loadGeneration.value > afterNew && viewModel.value.value.text == "# Gen" }
            val afterOpen = viewModel.loadGeneration.value

            val first =
                viewModel.tabs.value
                    .first()
                    .id
            viewModel.switchTab(first)
            waitFor { viewModel.loadGeneration.value > afterOpen }
        }

    @Test
    fun `brouillon vierge - point de sauvegarde virtuel sans écriture disque`() =
        runTest(dispatcher) {
            val viewModel = newViewModel()
            val demoBefore = viewModel.documentFile.readText()

            viewModel.newTab()
            waitFor {
                viewModel.value.value.text
                    .isEmpty() &&
                    viewModel.savedText.value == null
            }

            viewModel.onTextChange("brouillon sans fichier")
            assertFalse(viewModel.isSaved.value)

            // L'autosave marque sauvé sans écrire : pas d'URI, pas le démo.
            waitFor { viewModel.isSaved.value }
            assertEquals("brouillon sans fichier", viewModel.savedText.value)
            assertEquals("brouillon sans fichier", viewModel.value.value.text)
            assertNull(viewModel.currentUri.value)
            assertEquals(demoBefore, viewModel.documentFile.readText())
        }
}
