package dev.quarkdown.editor.android.export

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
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
 *
 * `openPdf` (lecture dans une app externe) est testable : seule la résolution
 * d'intent et le lancement sont en jeu, ombres Robolectric comprises.
 */
@RunWith(RobolectricTestRunner::class)
class PdfExporterTest : QuarkdownTest() {
    private lateinit var context: Context
    private lateinit var application: Application
    private lateinit var exporter: PdfExporter
    private lateinit var outDir: File

    @Before
    fun setUp() {
        application = RuntimeEnvironment.getApplication()
        context = application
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

    @Test
    fun `openPdf - aucun lecteur installe leve PdfOpenException`() {
        try {
            exporter.openPdf(Uri.parse("content://documents/quarkdown.pdf"))
            throw AssertionError("PdfOpenException attendue")
        } catch (e: PdfOpenException) {
            assertTrue(e.userMessage.contains("Aucune application"))
        }
    }

    @Test
    fun `openPdf - lecteur disponible lance ACTION_VIEW avec permission de lecture`() {
        val uri = Uri.parse("content://documents/quarkdown.pdf")
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf"),
            ResolveInfo().apply {
                activityInfo =
                    ActivityInfo().apply {
                        packageName = "com.example.pdfreader"
                        name = "ReaderActivity"
                    }
            },
        )

        exporter.openPdf(uri)

        val started = shadowOf(application).getNextStartedActivity()
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("application/pdf", started.type)
        assertEquals(uri, started.data)
        assertTrue(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }
}
