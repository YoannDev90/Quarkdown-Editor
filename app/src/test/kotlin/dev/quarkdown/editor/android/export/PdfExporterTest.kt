package dev.quarkdown.editor.android.export

import android.content.Context
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests de l'export PDF : garde-fous d'erreur explicite (fichier manquant,
 * timeout de rendu) sans crash ni PDF partiel silencieux.
 *
 * Non testable en unit : le chemin complet (pagination paged.js, rasterisation
 * des bandes A4, ouverture du descripteur de destination, plafond [MAX_PAGES])
 * dépend d'une [android.webkit.WebView] réelle — Robolectric fournit un shadow
 * qui n'exécute pas le JS ni les callbacks `WebViewClient.onPageFinished`, donc
 * `awaitPageReady` ne peut jamais aboutir en test. Ces chemins sont couverts
 * par le comportement en device/emulator ; les garde-fous amont sont testés ici.
 */
@RunWith(RobolectricTestRunner::class)
class PdfExporterTest : QuarkdownTest() {
    private lateinit var context: Context
    private lateinit var exporter: PdfExporter
    private lateinit var outDir: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        exporter = PdfExporter(context)
        outDir = File(context.cacheDir, "pdf-export-test").apply { mkdirs() }
    }

    @Test
    fun `exportPdf - fichier source manquant leve PdfExportException`() =
        runBlocking {
            try {
                exporter.exportPdf(File(outDir, "absent.html"), android.net.Uri.EMPTY)
                throw AssertionError("PdfExportException attendue")
            } catch (e: PdfExportException) {
                assertTrue(e.userMessage.contains("introuvable"))
            }
        }

    @Test
    fun `awaitRenderReady - delai expire sans signal de fin leve PdfExportException`() =
        runBlocking {
            try {
                exporter.awaitRenderReady(timeoutMs = 0L) { false }
                throw AssertionError("PdfExportException attendue")
            } catch (e: PdfExportException) {
                assertTrue(e.userMessage.contains("délai"))
            }
        }

    @Test
    fun `awaitRenderReady - rendu deja pret retourne sans exception`() =
        runBlocking {
            exporter.awaitRenderReady { true }
        }

    @Test
    fun `awaitRenderReady - delai expire apres polls infructueux`() =
        runBlocking {
            var polls = 0
            try {
                exporter.awaitRenderReady(timeoutMs = 100L) {
                    polls++
                    false
                }
                throw AssertionError("PdfExportException attendue")
            } catch (e: PdfExportException) {
                assertTrue("Au moins un sondage effectué", polls >= 1)
                assertTrue(e.userMessage.contains("délai"))
            }
        }
}
