package dev.quarkdown.editor.android.ui.files

import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.document.RecentEntry
import dev.quarkdown.editor.android.document.RecentStore
import dev.quarkdown.editor.android.document.documentDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Tests de [RecentsViewModel] : remove, max entries, état initial.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RecentsViewModelTest : QuarkdownTest() {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        kotlinx.coroutines.runBlocking {
            application.documentDataStore.edit { it.clear() }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun waitFor(
        timeoutMs: Long = 10_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            scheduler.advanceTimeBy(50)
            scheduler.runCurrent()
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Condition non atteinte en ${timeoutMs}ms")
            }
            Thread.sleep(10)
        }
    }

    @Test
    fun `init - recents est vide sans entrees`() =
        runTest(dispatcher) {
            val viewModel = RecentsViewModel(application)
            scheduler.advanceUntilIdle()

            assertTrue(viewModel.recents.value.isEmpty())
        }

    @Test
    fun `recents - reflete le contenu du RecentStore`() =
        runTest(dispatcher) {
            val store = RecentStore(application)
            store.add(RecentEntry("uri://a", "A", 100))
            store.add(RecentEntry("uri://b", "B", 200))

            val viewModel = RecentsViewModel(application)
            waitFor { viewModel.recents.value.size == 2 }

            assertEquals(2, viewModel.recents.value.size)
            assertEquals("B", viewModel.recents.value[0].displayName)
            assertEquals("A", viewModel.recents.value[1].displayName)
        }

    @Test
    fun `remove - supprime l entree et met a jour le flow`() =
        runTest(dispatcher) {
            val store = RecentStore(application)
            store.add(RecentEntry("uri://a", "A", 100))
            store.add(RecentEntry("uri://b", "B", 200))

            val viewModel = RecentsViewModel(application)
            waitFor { viewModel.recents.value.size == 2 }

            viewModel.remove(viewModel.recents.value[0])

            waitFor { viewModel.recents.value.size == 1 }
            assertEquals(1, viewModel.recents.value.size)
            assertEquals("A", viewModel.recents.value[0].displayName)
        }

    @Test
    fun `max entries - au dela de 20 le RecentStore evince les plus anciens`() =
        runTest(dispatcher) {
            val store = RecentStore(application)
            for (i in 1..25) {
                store.add(RecentEntry("uri://$i", "Doc $i", i.toLong()))
            }

            val viewModel = RecentsViewModel(application)
            waitFor { viewModel.recents.value.size == 20 }

            assertEquals(20, viewModel.recents.value.size)
            // Les 5 plus anciens évincés.
            assertTrue(viewModel.recents.value.none { it.uri == "uri://1" })
            assertTrue(viewModel.recents.value.none { it.uri == "uri://5" })
            assertEquals("uri://25", viewModel.recents.value[0].uri)
        }
}
