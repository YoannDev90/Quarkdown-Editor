package dev.quarkdown.editor.android.compiler

import android.content.Context
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Tests de compilation réelle du pipeline Quarkdown in-process. */
@RunWith(RobolectricTestRunner::class)
class QdCompilerTest : QuarkdownTest() {
    private lateinit var context: Context
    private lateinit var compiler: QdCompiler
    private lateinit var outDir: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        compiler = QdCompiler(context)
        outDir = File(context.cacheDir, "compile-test")
    }

    @Test
    fun `compile - document simple produit index html`() =
        runBlocking {
            val html = compiler.compileToHtml("# Titre\n\nUn paragraphe *simple*.", outDir)

            assertTrue(html.isFile)
            assertEquals("index.html", html.name)
            val content = html.readText()
            assertTrue("Le titre est rendu", content.contains("Titre"))
            assertTrue("Le paragraphe est rendu", content.contains("paragraphe"))
            // La sortie pointe bien dans le dossier demandé.
            assertTrue(html.absolutePath.startsWith(outDir.absolutePath))
        }

    @Test
    fun `compile - accents et emoji passent intacts`() =
        runBlocking {
            val html = compiler.compileToHtml("# Café ☕\n\nDéjà **vieux** 🚀", outDir)

            val content = html.readText()
            assertTrue(content.contains("Café"))
            assertTrue(content.contains("🚀"))
        }

    @Test
    fun `compile - fonctions Quarkdown exécutées`() =
        runBlocking {
            val html = compiler.compileToHtml("![](<set page.title \"Mon Titre\">)\n\nContenu.", outDir)

            val content = html.readText()
            assertTrue("La fonction .page.title est appliquée", content.contains("Mon Titre"))
        }

    @Test
    fun `compile - document vide produit quand même un html`() =
        runBlocking {
            val html = compiler.compileToHtml("", outDir)

            assertTrue(html.isFile)
        }

    @Test
    fun `compile - recompilation dans le même dossier écrase le résultat`() =
        runBlocking {
            compiler.compileToHtml("# Premier", outDir)
            val second = compiler.compileToHtml("# Second", outDir)

            assertTrue(second.isFile)
            val content = second.readText()
            assertTrue(content.contains("Second"))
        }

    @Test
    fun `compile - sortie dans un dossier séparé`() =
        runBlocking {
            val outA = File(context.cacheDir, "out-a")
            val outB = File(context.cacheDir, "out-b")

            val htmlA = compiler.compileToHtml("# Un", outA)
            val htmlB = compiler.compileToHtml("# Deux", outB)

            assertTrue(htmlA.absolutePath.startsWith(outA.absolutePath))
            assertTrue(htmlB.absolutePath.startsWith(outB.absolutePath))
        }
}
