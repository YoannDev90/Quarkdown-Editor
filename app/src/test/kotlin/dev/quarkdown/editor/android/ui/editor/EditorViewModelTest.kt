package dev.quarkdown.editor.android.ui.editor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.document.documentDataStore
import dev.quarkdown.editor.document.DocumentIntentBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Tests du ViewModel éditeur : chargement du document, état sauvegarde,
 * écriture débouncée sur disque, seed du document de démonstration,
 * ouverture/sauvegarde SAF, texte partagé.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest : QuarkdownTest() {
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        // Vider le replay du bus avant toute avance du scheduler : le drain
        // ci-dessous le ferait sinon consommer par un VM fuité, qui ré-émettrait
        // ou ré-appliquerait l'intention restante sur le test suivant.
        DocumentIntentBus.reset()
        // Le DataStore est partagé par la classe : un edit laissé par le test
        // précédent peut encore détenir son mutex, auquel cas ce clear est
        // abandonné silencieusement (withTimeoutOrNull) et l'URI de son onglet
        // serait restaurée au démarrage du VM suivant (loadInitialTab). On
        // draine puis on vide, en boucle bornée, jusqu'à état réellement vide.
        repeat(DATASTORE_CLEAR_ATTEMPTS) {
            drainLeftoverDataStoreWrites()
            if (clearDataStore()) return
        }
        fail("Le DataStore n'a pas pu être vidé après $DATASTORE_CLEAR_ATTEMPTS tentatives")
    }

    /**
     * Vide le DataStore partagé sans verrouiller la reprise des `edit` orphelins.
     *
     * Un edit laissé par le test précédent a pour continuation le scheduler
     * Main : l'attendre avec `runBlocking` sur ce thread le verrouille jusqu'au
     * timeout — c'est les 10 s perdus par test. Le clear part donc sur un
     * thread séparé pendant que ce thread continue d'avancer le scheduler, ce
     * qui rend la main à l'orphelin et libère son mutex.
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
     * Un `edit` DataStore laissé par le test précédent peut encore détenir son
     * mutex : sa reprise (fin d'IO réel) est une continuation sur le scheduler
     * Main, qu'aucun `runBlocking` ne débloque — sans cet échange, le `edit` de
     * [setUp] attend jusqu'au kill 30 s de la règle QuarkdownTest (§6 bis).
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

        /** Garde-fou : ne jamais bloquer 5 s si un mutex DataStore est orphelin. */
        private const val DATASTORE_CLEAR_TIMEOUT_MS = 5_000L

        /** Tentatives drain+clear : un clear peut être abandonné par le timeout. */
        private const val DATASTORE_CLEAR_ATTEMPTS = 3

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
    fun `onSharedTextReceived - ouvre un onglet brouillon sans toucher au demo`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            val demoBefore = viewModel.documentFile.readText()

            viewModel.onSharedTextReceived("Texte partagé")

            // onSharedTextReceived lance une coroutine : attendre la prise en compte.
            waitFor { viewModel.value.value.text == "Texte partagé" }
            assertEquals("Texte partagé", viewModel.value.value.text)
            assertFalse(viewModel.isSaved.value)
            waitFor { viewModel.tabs.value.size == 2 }
            assertNull(viewModel.currentUri.value)
            // Point de sauvegarde virtuel en mémoire : pas d'écriture disque (plan 6 §2).
            waitFor { viewModel.isSaved.value }
            assertEquals("Texte partagé", viewModel.savedText.value)
            assertEquals(demoBefore, viewModel.documentFile.readText())
        }

    // ── §6 : tests manquants ────────────────────────────────────────────────

    @Test
    fun `DocumentIntentBus - offer intents collecte par le ViewModel`() =
        runTest(dispatcher) {
            val external = File(application.cacheDir, "bus.qd")
            external.writeText("# Via bus")

            // Attendre l'abonnement AVANT d'émettre : un collecteur laissé par
            // un test précédent appellerait reset() et viderait le replay.
            val subscriptions = DocumentIntentBus.intentSubscriptionCount.value
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            waitFor { DocumentIntentBus.intentSubscriptionCount.value > subscriptions }

            DocumentIntentBus.offer(Uri.fromFile(external).toString())

            waitFor { viewModel.value.value.text == "# Via bus" }
            assertEquals("# Via bus", viewModel.value.value.text)
        }

    @Test
    fun `DocumentIntentBus - offerSharedText injecte dans l editeur`() =
        runTest(dispatcher) {
            val subscriptions = DocumentIntentBus.sharedTextSubscriptionCount.value
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            waitFor { DocumentIntentBus.sharedTextSubscriptionCount.value > subscriptions }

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
    fun `openFromUri - URI differente cree un onglet et preserve le buffer dirty`() =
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

            // Ouvrir une URI différente : nouvel onglet, plus aucun dialogue,
            // le buffer de l'onglet A est préservé et flushé sur son fichier.
            viewModel.openFromUri(Uri.fromFile(fileB))
            waitFor { viewModel.value.value.text == "B" }
            assertEquals(3, viewModel.tabs.value.size)
            waitFor { fileA.readText() == "A modifié" }

            val tabA = viewModel.tabs.value.first { it.uri == Uri.fromFile(fileA).toString() }
            viewModel.switchTab(tabA.id)
            waitFor { viewModel.value.value.text == "A modifié" }
            assertEquals(tabA.id, viewModel.activeTabId.value)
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

            // L'UI efface le message après affichage.
            viewModel.consumeLastError()
            assertNull(viewModel.lastError.value)
        }

    @Test
    fun `openFromUri - brouillon fallback reste dans son onglet separe`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            // Mode fallback : aucune URI courante, mais le buffer est modifié.
            assertNull(viewModel.currentUri.value)
            viewModel.onTextChange("brouillon")
            assertFalse(viewModel.isSaved.value)

            val target = File(application.cacheDir, "fallback-target.qd")
            target.writeText("cible")
            viewModel.openFromUri(Uri.fromFile(target))

            // L'ouverture crée un onglet : le brouillon n'est pas écrasé, le
            // flush de bascule l'a écrit sur le démo (dont il est propriétaire).
            waitFor { viewModel.value.value.text == "cible" }
            assertEquals(2, viewModel.tabs.value.size)
            waitFor { viewModel.documentFile.readText() == "brouillon" }

            val draft = viewModel.tabs.value.first { it.uri == null }
            viewModel.switchTab(draft.id)
            waitFor { viewModel.value.value.text == "brouillon" }
            assertTrue(viewModel.isSaved.value)
        }

    @Test
    fun `regrant - grant révoqué bascule en brouillon puis reécrit après redonner`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            val uri = Uri.parse("content://com.quarkdown.test/regrant.qd")
            val writes = mutableListOf<String>()
            armRegrant(viewModel, uri, writes)
            assertEquals("pré-adoption", writes.first())

            // Grant tombé pendant une écriture → demande de re-grant + brouillon.
            waitFor { viewModel.regrantRequest.value != null }
            assertEquals(uri.toString(), viewModel.regrantRequest.value)
            waitFor { viewModel.lastError.value != null }
            assertTrue(viewModel.lastError.value!!.contains("Accès perdu"))
            waitFor { viewModel.currentUri.value == null }
            assertFalse(viewModel.isReadOnly.value)
            waitFor { viewModel.isSaved.value }
            assertEquals("brouillon révoqué", viewModel.value.value.text)
            waitFor { viewModel.documentFile.readText() == "brouillon révoqué" }

            // Redonner le même accès : l'URI redevient la cible, buffer réécrit.
            viewModel.onRegrantPicked(uri)
            waitFor { viewModel.currentUri.value == uri.toString() }
            waitFor { viewModel.regrantRequest.value == null }
            waitFor { viewModel.isSaved.value }
            assertEquals("brouillon révoqué", writes.last())
            assertEquals("brouillon révoqué", viewModel.value.value.text)
        }

    @Test
    fun `regrant - URI differente de celle perdue consomme la demande seule`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            val uri = Uri.parse("content://com.quarkdown.test/regrant-other.qd")
            armRegrant(viewModel, uri, writes = mutableListOf())
            waitFor { viewModel.regrantRequest.value != null }

            viewModel.onRegrantPicked(Uri.parse("content://com.quarkdown.test/autre.qd"))

            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()
            assertNull(viewModel.regrantRequest.value)
            // Le brouillon local reste la cible : pas d'adoption sauvage.
            assertNull(viewModel.currentUri.value)
            assertEquals("brouillon révoqué", viewModel.value.value.text)
        }

    /**
     * Adopte [uri] puis fait tomber son grant : la première écriture passe,
     * l'écriture suivante lève [SecurityException] (grant révoqué). Chaque
     * contenu réellement écrit est ajouté à [writes].
     */
    private fun armRegrant(
        viewModel: EditorViewModel,
        uri: Uri,
        writes: MutableList<String>,
    ) {
        var opens = 0
        shadowOf(application.contentResolver).registerOutputStreamSupplier(uri) {
            when (opens++) {
                0 -> capturingStream(writes)
                1 -> throw SecurityException("grant révoqué")
                else -> capturingStream(writes)
            }
        }
        viewModel.onTextChange("pré-adoption")
        viewModel.saveToNewUri(uri)
        waitFor { viewModel.currentUri.value == uri.toString() && viewModel.isSaved.value }
        viewModel.onTextChange("brouillon révoqué")
        viewModel.saveToUri()
    }

    /** Flux mémoire qui publie sa chaîne UTF-8 à la fermeture. */
    private fun capturingStream(writes: MutableList<String>) =
        object : java.io.OutputStream() {
            private val buffer = ByteArrayOutputStream()

            override fun write(b: Int) = buffer.write(b)

            override fun write(
                b: ByteArray,
                off: Int,
                len: Int,
            ) = buffer.write(b, off, len)

            override fun close() {
                writes += buffer.toString("UTF-8")
            }
        }

    @Test
    fun `saveToNewUri - ecrit le buffer sur une URI content et l adopte`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            val uri = Uri.parse("content://com.quarkdown.test/save-as.qd")
            val writes = mutableListOf<String>()
            shadowOf(application.contentResolver).registerOutputStreamSupplier(uri) {
                object : java.io.OutputStream() {
                    private val buffer = ByteArrayOutputStream()

                    override fun write(b: Int) = buffer.write(b)

                    override fun write(
                        b: ByteArray,
                        off: Int,
                        len: Int,
                    ) = buffer.write(b, off, len)

                    override fun close() {
                        writes += buffer.toString("UTF-8")
                    }
                }
            }

            viewModel.onTextChange("# Enregistré sous")
            viewModel.saveToNewUri(uri)

            waitFor { writes.isNotEmpty() }
            assertEquals("# Enregistré sous", writes.first())
            waitFor { viewModel.currentUri.value == uri.toString() }
            assertEquals(uri.toString(), viewModel.currentUri.value)
            waitFor { viewModel.isSaved.value }
        }

    @Test
    fun `saveToNewUri - enregistre le nom d affichage du ContentResolver`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            val uri = Uri.parse("content://com.quarkdown.test/named-save-as.qd")
            shadowOf(application.contentResolver).registerOutputStream(uri, ByteArrayOutputStream())
            val cursor =
                org.robolectric.fakes.RoboCursor().apply {
                    setColumnNames(listOf(android.provider.OpenableColumns.DISPLAY_NAME))
                    setResults(arrayOf(arrayOf("mes-notes.qd")))
                }
            shadowOf(application.contentResolver).setCursor(uri, cursor)

            viewModel.onTextChange("contenu")
            viewModel.saveToNewUri(uri)

            val displayNameKey = stringPreferencesKey("display_name")

            fun persistedName(): String? =
                kotlinx.coroutines.runBlocking {
                    application.documentDataStore.data.first()[displayNameKey]
                }
            waitFor { persistedName() == "mes-notes.qd" }
            assertEquals("mes-notes.qd", persistedName())
        }

    @Test
    fun `openFromUri - URI content sans flux signale une erreur sans ecraser le buffer`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            val demoContent = viewModel.value.value.text

            // content:// sans flux enregistré : la lecture lève, le VM doit
            // signaler l'erreur au lieu de crasher et conserver le buffer.
            viewModel.openFromUri(Uri.parse("content://auth/crash.qd"))

            waitFor { viewModel.lastError.value != null }
            assertTrue(viewModel.lastError.value!!.contains("illisible"))
            assertEquals(demoContent, viewModel.value.value.text)
            assertNull(viewModel.currentUri.value)
        }

    @Test
    fun `saveToNewUri - echec d ecriture signale une erreur et ne devient pas courante`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            // content:// sans flux enregistré : writeText lève au moment de l'écriture.
            val uri = Uri.parse("content://auth/failing-save.qd")
            viewModel.onTextChange("brouillon à échouer")
            viewModel.saveToNewUri(uri)

            waitFor { viewModel.lastError.value != null }
            assertTrue(viewModel.lastError.value!!.contains("Échec"))
            assertNull(viewModel.currentUri.value)
            assertEquals("brouillon à échouer", viewModel.value.value.text)
        }

    @Test
    fun `saveToUri - echec bascule en brouillon local et signale lastError`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            // Adopter une URI valide, puis faire disparaître son flux : la
            // prochaine écriture lève IOException, le VM abandonne l'URI ET
            // signale (le brouillon reste conservé sur l'appareil).
            val uri = Uri.parse("content://com.quarkdown.test/failing-save-to.qd")
            shadowOf(application.contentResolver).registerOutputStreamSupplier(uri) {
                ByteArrayOutputStream()
            }
            viewModel.onTextChange("pré-adoption")
            viewModel.saveToNewUri(uri)
            waitFor { viewModel.currentUri.value == uri.toString() && viewModel.isSaved.value }

            shadowOf(application.contentResolver).registerOutputStreamSupplier(uri) {
                throw java.io.IOException("flux perdu")
            }
            viewModel.onTextChange("à sauver")
            viewModel.saveToUri()

            waitFor { viewModel.lastError.value != null }
            assertTrue(viewModel.lastError.value!!.contains("Échec"))
            assertTrue(viewModel.lastError.value!!.contains("brouillon"))
            waitFor { viewModel.currentUri.value == null }
            assertFalse(viewModel.isReadOnly.value)
            waitFor { viewModel.isSaved.value }
            assertEquals("à sauver", viewModel.value.value.text)
            waitFor { viewModel.documentFile.readText() == "à sauver" }
        }

    @Test
    fun `isReadOnly - suit l URI courante et reste faux en fallback`() =
        runTest(dispatcher) {
            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }
            // Mode fallback démo : jamais en lecture seule.
            assertFalse(viewModel.isReadOnly.value)

            // URI courante sans grant persisté : writable par défaut.
            val uri = Uri.parse("content://com.quarkdown.test/rw-linked.qd")
            shadowOf(application.contentResolver).registerOutputStream(uri, ByteArrayOutputStream())
            viewModel.onTextChange("texte")
            viewModel.saveToNewUri(uri)
            waitFor { viewModel.currentUri.value == uri.toString() }
            assertFalse(viewModel.isReadOnly.value)
        }

    // ── .editorconfig appliqué au point unique saveCurrent (plan 6 §5) ──────

    @Test
    fun `editorconfig - trim et ligne finale appliqués à l'écriture SAF`() =
        runTest(dispatcher) {
            val directory = File(application.cacheDir, "editorconfig-uri").apply { mkdirs() }
            val note = File(directory, "note.qd")
            note.writeText("contenu")
            File(directory, ".editorconfig")
                .writeText("[*]\ntrim_trailing_whitespace = true\ninsert_final_newline = true\n")

            val viewModel = EditorViewModel(application)
            waitFor {
                viewModel.value.value.text
                    .isNotEmpty()
            }

            viewModel.openFromUri(Uri.fromFile(note))
            waitFor { viewModel.value.value.text == "contenu" && viewModel.isSaved.value }
            waitFor { viewModel.editorConfig.value.trimTrailing }

            viewModel.onTextChange("ligne   \nfin")

            waitFor(timeoutMs = 15_000) { note.readText() == "ligne\nfin\n" }
            assertEquals("ligne\nfin\n", note.readText())
            // Le buffer affiché n'est pas normalisé, seule l'écriture l'est.
            assertEquals("ligne   \nfin", viewModel.value.value.text)
        }

    @Test
    fun `editorconfig - trim appliqué aussi à l'écriture du fichier démo`() =
        runTest(dispatcher) {
            val documents = File(application.filesDir, "documents").apply { mkdirs() }
            val configFile = File(documents, ".editorconfig")
            configFile.writeText("[*]\ntrim_trailing_whitespace = true\ninsert_final_newline = true\n")
            try {
                val viewModel = EditorViewModel(application)
                waitFor {
                    viewModel.value.value.text
                        .isNotEmpty() &&
                        viewModel.isSaved.value
                }
                waitFor { viewModel.editorConfig.value.trimTrailing }

                viewModel.onTextChange("brouillon   \nfin")

                waitFor(timeoutMs = 15_000) { viewModel.documentFile.readText() == "brouillon\nfin\n" }
                assertEquals("brouillon   \nfin", viewModel.value.value.text)
            } finally {
                configFile.delete()
            }
        }
}
