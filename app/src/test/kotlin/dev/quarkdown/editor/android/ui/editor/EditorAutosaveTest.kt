package dev.quarkdown.editor.android.ui.editor

import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.document.documentDataStore
import dev.quarkdown.editor.document.PersistedSession
import dev.quarkdown.editor.document.decodeSession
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Récupération après arrêt brutal : la session porte les brouillons. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorAutosaveTest : QuarkdownTest() {
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        repeat(DATASTORE_CLEAR_ATTEMPTS) {
            drainLeftoverDataStoreWrites()
            if (clearDataStore()) {
                sessionFile().delete()
                return
            }
        }
        fail("Le DataStore n'a pas pu être vidé après $DATASTORE_CLEAR_ATTEMPTS tentatives")
    }

    private fun sessionFile() = File(application.filesDir, "tab_session.txt")

    private fun readSession(): PersistedSession? =
        sessionFile().takeIf { it.exists() }?.let { runCatching { decodeSession(it.readText()) }.getOrNull() }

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
                "clear-documentDataStore-autosave",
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

    private fun drainLeftoverDataStoreWrites() {
        repeat(3) {
            scheduler.advanceUntilIdle()
            Thread.sleep(100)
            scheduler.advanceUntilIdle()
        }
    }

    @After
    fun tearDown() {
        repeat(5) {
            Thread.sleep(100)
            scheduler.advanceUntilIdle()
        }
    }

    companion object {
        private val scheduler = TestCoroutineScheduler()
        private val dispatcher = StandardTestDispatcher(scheduler)
        private const val DATASTORE_CLEAR_TIMEOUT_MS = 5_000L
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

    private fun waitFor(
        timeoutMs: Long = 10_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            scheduler.advanceTimeBy(100)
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
    fun `unsaved draft survives a cold start`() =
        runTest(dispatcher) {
            val first = newViewModel()
            first.newTab()
            waitFor {
                first.value.value.text
                    .isEmpty() &&
                    first.activeTabId.value != null
            }

            val draft = "# Brouillon jamais enregistré\n\nDu texte."
            first.onTextChange(draft)
            waitFor { readSession()?.tabs?.any { it.uri == null && it.text == draft } == true }

            // Nouveau ViewModel : le process a été tué avant toute sauvegarde.
            val second = EditorViewModel(application)
            waitFor { second.value.value.text == draft }
            assertFalse(second.isSaved.value)
            assertTrue(second.tabs.value.any { it.name.isNotBlank() })
        }
}
