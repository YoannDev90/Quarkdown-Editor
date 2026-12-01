package dev.quarkdown.editor.android.ui.files

import android.net.Uri
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Recherche multi-fichiers sur une racine `file://` (workspace interne). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TreeSearchTest : QuarkdownTest() {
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

    private fun waitFor(
        timeoutMs: Long = 20_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) error("condition non atteinte")
            scheduler.advanceUntilIdle()
            Thread.sleep(5)
        }
    }

    @Test
    fun `search walks subdirectories and reports the matching line`() {
        val root = tmp.newFolder("root")
        File(root, "a.qd").writeText("alpha\nbeta")
        File(root, "sub").mkdirs()
        File(root, "sub/b.md").writeText("gamma beta")
        File(root, "image.png").writeText("beta")
        File(root, ".secret.qd").writeText("beta")

        val viewModel = TreeViewModel(application)
        viewModel.openRoot(Uri.fromFile(root).toString())
        waitFor { viewModel.state.value?.loading == false }

        viewModel.search("beta")
        waitFor { !viewModel.search.value.running && viewModel.search.value.query == "beta" }

        val hits = viewModel.search.value.hits
        assertEquals(2, hits.size)
        assertTrue(hits.any { it.path == "a.qd" && it.line == 2 && it.snippet == "beta" })
        assertTrue(hits.any { it.path == "sub/b.md" && it.line == 1 })
        assertFalse(viewModel.search.value.truncated)
        assertEquals(2, viewModel.search.value.scannedFiles)
    }

    @Test
    fun `empty query closes the search`() {
        val root = tmp.newFolder("root2")
        File(root, "a.qd").writeText("beta")

        val viewModel = TreeViewModel(application)
        viewModel.openRoot(Uri.fromFile(root).toString())
        waitFor { viewModel.state.value?.loading == false }

        viewModel.search("beta")
        waitFor {
            !viewModel.search.value.running &&
                viewModel.search.value.hits
                    .isNotEmpty()
        }

        viewModel.search("   ")
        assertTrue(
            viewModel.search.value.hits
                .isEmpty(),
        )
        assertEquals("", viewModel.search.value.query)
    }
}
