package dev.quarkdown.editor.android.lsp

import android.content.Context
import dev.quarkdown.editor.android.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Tests de l'extraction paresseuse du catalogue de docs LSP depuis les assets. */
@RunWith(RobolectricTestRunner::class)
class DocInstallerTest : QuarkdownTest() {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    @Test
    fun `install - extrait les docs et écrit le marqueur`() {
        val root = DocInstaller.install(context)

        assertEquals(File(context.filesDir, "quarkdown-install"), root)
        val docs = File(root, "docs")
        assertTrue(docs.isDirectory)
        assertTrue(File(root, ".extracted").isFile)
        // Le catalogue stdlib contient des sous-dossiers par module.
        assertTrue(docs.listFiles().isNullOrEmpty().not())
    }

    @Test
    fun `install - second appel est un no-op`() {
        val root = DocInstaller.install(context)
        val docs = File(root, "docs")
        val marker = File(root, ".extracted")

        // Pose un témoin : un second install ne doit pas réextraire.
        val sentinel = File(docs, "sentinel.txt")
        sentinel.writeText("keep")

        val second = DocInstaller.install(context)

        assertEquals(root, second)
        assertTrue("Le marqueur ne doit pas être réécrit", sentinel.isFile)
        assertEquals("keep", sentinel.readText())
    }

    @Test
    fun `install - extrait à nouveau si le marqueur a disparu`() {
        val root = DocInstaller.install(context)
        val docs = File(root, "docs")
        val marker = File(root, ".extracted")
        val sentinel = File(docs, "sentinel.txt")
        sentinel.writeText("stale")
        assertTrue(marker.delete())

        val again = DocInstaller.install(context)

        assertEquals(root, again)
        assertTrue(File(again, "docs").isDirectory)
        assertTrue(File(again, ".extracted").isFile)
        assertTrue("Docs recopiées sans le témoin obsolète", !sentinel.exists())
    }

    @Test
    fun `install - extrait à nouveau si le dossier docs a disparu`() {
        val root = DocInstaller.install(context)
        val docs = File(root, "docs")
        assertTrue(docs.deleteRecursively())

        val again = DocInstaller.install(context)

        assertTrue(File(again, "docs").isDirectory)
        assertTrue(File(again, ".extracted").isFile)
    }
}
