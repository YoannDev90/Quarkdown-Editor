package dev.quarkdown.editor.android.export

import android.content.Context
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.compiler.QdCompiler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests de l'export HTML autonome : inlining des scripts, feuilles de style
 * (avec @import et url()), images, et nommage du fichier de sortie.
 */
@RunWith(RobolectricTestRunner::class)
class HtmlExporterTest : QuarkdownTest() {
    private lateinit var context: Context
    private lateinit var exporter: HtmlExporter
    private lateinit var outDir: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        exporter = HtmlExporter(context)
        outDir = File(context.cacheDir, "export-test").apply { mkdirs() }
    }

    private fun writeCompilation(
        html: String,
        resources: Map<String, String> = emptyMap(),
    ): File {
        resources.forEach { (path, content) ->
            val file = File(outDir, path)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
        val index = File(outDir, "index.html")
        index.writeText(html)
        return index
    }

    @Test
    fun `exportHtml - produit un fichier autonome dans le cache`() =
        runBlocking {
            val source = writeCompilation("<html><head><title>Mon Document</title></head><body>Contenu</body></html>")

            val exported = exporter.exportHtml(source)

            assertTrue(exported.isFile)
            assertTrue(exported.absolutePath.contains("exports"))
            assertEquals("mon-document", exported.nameWithoutExtension.substringBeforeLast('-'))
            assertTrue(exported.readText().contains("Contenu"))
        }

    @Test
    fun `exportHtml - les scripts src sont inlinés`() =
        runBlocking {
            val source =
                writeCompilation(
                    html = """<html><head><script src="./script/app.js"></script></head><body></body></html>""",
                    resources = mapOf("script/app.js" to "console.log('inlined');"),
                )

            val exported = exporter.exportHtml(source)
            val text = exported.readText()

            assertFalse("Plus de script externe", text.contains("""src="./script/app.js""""))
            assertTrue("Script inliné", text.contains("console.log('inlined');"))
        }

    @Test
    fun `exportHtml - les feuilles de style avec @import et url sont inlinées`() =
        runBlocking {
            val source =
                writeCompilation(
                    html = """<html><head><link href="./theme/theme.css" rel="stylesheet"></head><body></body></html>""",
                    resources =
                        mapOf(
                            "theme/theme.css" to """@import "colors.css"; body { background: url("bg.png"); }""",
                            "theme/colors.css" to "h1 { color: red; }",
                            "theme/bg.png" to "PNGDATA",
                        ),
                )

            val exported = exporter.exportHtml(source)
            val text = exported.readText()

            assertFalse("Plus de link externe", text.contains("""href="./theme/theme.css""""))
            assertFalse("Plus d'@import externe", text.contains("@import"))
            assertTrue("CSS importée inlinée", text.contains("h1 { color: red; }"))
            assertTrue("url() converti en data-URI", text.contains("url(\"data:image/png;base64,"))
        }

    @Test
    fun `exportHtml - les images relatives sont inlinées`() =
        runBlocking {
            val source =
                writeCompilation(
                    html = """<html><body><img src="./media/pic.png"></body></html>""",
                    resources = mapOf("media/pic.png" to "PNGDATA"),
                )

            val exported = exporter.exportHtml(source)
            val text = exported.readText()

            assertFalse("Plus d'image externe", text.contains("""src="./media/pic.png""""))
            assertTrue("Image en data-URI", text.contains("""src="data:image/png;base64,"""))
        }

    @Test
    fun `exportHtml - un titre explicite prime sur le titre du document`() =
        runBlocking {
            val source = writeCompilation("<html><head><title>Ignoré</title></head><body></body></html>")

            val exported = exporter.exportHtml(source, title = "Rapport final/2026")

            assertEquals("rapport-final-2026", exported.nameWithoutExtension.substringBeforeLast('-'))
        }

    @Test
    fun `exportHtml - fichier source manquant leve HtmlExportException`() =
        runBlocking {
            try {
                exporter.exportHtml(File(outDir, "absent.html"))
                throw AssertionError("HtmlExportException attendue")
            } catch (e: HtmlExportException) {
                assertTrue(e.userMessage.contains("introuvable"))
            }
        }

    @Test
    fun `exportHtml - référence manquante est laissée intacte`() =
        runBlocking {
            val source =
                writeCompilation(
                    html = """<html><head><script src="./script/missing.js"></script></head><body></body></html>""",
                )

            val exported = exporter.exportHtml(source)

            assertTrue("La référence reste telle quelle", exported.readText().contains("""src="./script/missing.js""""))
        }

    @Test
    fun `exportHtml - compilation Quarkdown reelle devient autonome`() =
        runBlocking {
            // Compilation réelle : sorties script/, lib/, theme/ avec symlinks.
            val realOutDir = File(context.cacheDir, "export-integration")
            val compiled =
                QdCompiler(context)
                    .compileToHtml("# Titre\n\nUn paragraphe *simple* avec \$x^2\$.", realOutDir)

            val exported = exporter.exportHtml(compiled)
            val text = exported.readText()

            assertTrue("Le contenu est présent", text.contains("Titre"))
            assertFalse("script/ inliné", text.contains("""src="./script/"""))
            assertFalse("lib/ inliné", text.contains("""href="./lib/"""))
            assertFalse("theme/ inliné", text.contains("""href="./theme/"""))
            assertTrue("Le CSS du thème est embarqué", text.contains("<style>"))
        }

    @Test
    fun `exportHtml - une reference hors du dossier de compilation reste externe`() =
        runBlocking {
            // `../secret.png` sort du dossier de compilation : ne doit pas être lu
            // ni encodé (divulgation) — la référence reste telle quelle.
            val outside = File(context.cacheDir, "secret.png").apply { writeText("SECRET") }
            try {
                val source = writeCompilation("""<html><body><img src="../secret.png"></body></html>""")

                val text = exporter.exportHtml(source).readText()

                assertFalse("Pas d'inline hors dossier", text.contains("U0VDUkVU"))
                assertTrue("Référence conservée", text.contains("""src="../secret.png""""))
            } finally {
                outside.delete()
            }
        }
}
