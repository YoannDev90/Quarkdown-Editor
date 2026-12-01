package dev.quarkdown.editor.android.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.preview.WebViewSandbox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil

/**
 * Erreur d'export PDF avec message destiné à l'utilisateur.
 */
class PdfExportException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Erreur d'ouverture du PDF dans une application externe, avec message
 * destiné à l'utilisateur.
 */
class PdfOpenException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Exporte la compilation Quarkdown en PDF via une WebView cachée.
 *
 * Le HTML est chargé dans une [WebView] hors écran à l'échelle A4-native de
 * paged.js (794×1123 px CSS, zoomé ×2 pour un rendu 192 dpi), laissé au repos
 * jusqu'à `window.isReady()` et `document.fonts.status`, puis découpé en bandes
 * verticales redessinées dans un [PdfDocument] A4 (595×842 pt).
 *
 * L'approche `PrintDocumentAdapter` n'est pas utilisable silencieusement :
 * ses callbacks (`LayoutResultCallback`, `WriteResultCallback`) ont un
 * constructeur package-private et `PrintManager.print()` impose l'UI système.
 *
 * Toutes les opérations WebView sont conduites sur le thread principal.
 */
class PdfExporter(
    context: Context,
) {
    private val appContext = context.applicationContext

    /**
     * Imprime le document [sourceHtml] (et ses ressources siblings) en A4 vers
     * [destination], typiquement une `content://` Uri issue de SAF.
     *
     * @throws PdfExportException si le rendu échoue ou expire.
     */
    suspend fun exportPdf(
        sourceHtml: File,
        destination: Uri,
    ) {
        if (!sourceHtml.isFile) {
            throw PdfExportException(appContext.getString(R.string.export_compiled_missing))
        }
        withContext(Dispatchers.Main) {
            val webView = createHiddenWebView()
            try {
                awaitPageReady(webView, sourceHtml)
                renderPdf(webView, destination)
            } finally {
                webView.destroy()
            }
        }
    }

    /**
     * Ouvre le PDF déjà écrit dans [destination] (URI `content://` SAF) dans une
     * application externe via `ACTION_VIEW`.
     *
     * La lecture se fait hors application : le lecteur système (thumbnails,
     * recherche, sélection de texte, liens) fait mieux qu'un rendu intégré, et
     * le fichier existe déjà — pas de copie ni de second export.
     *
     * @throws PdfOpenException si aucune activité ne sait lire un `application/pdf`
     *         (permission de lecture transmise par [Intent.FLAG_GRANT_READ_URI_PERMISSION]).
     */
    fun openPdf(destination: Uri) {
        val view =
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(destination, "application/pdf")
                // Le URI vient du CreateDocument SAF : on détient l'accès et on
                // le re-transmet au lecteur pour la durée de l'activité.
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        try {
            if (view.resolveActivity(appContext.packageManager) == null) {
                throw PdfOpenException(appContext.getString(R.string.pdf_no_viewer))
            }
            appContext.startActivity(view)
        } catch (e: ActivityNotFoundException) {
            throw PdfOpenException(appContext.getString(R.string.pdf_no_viewer), e)
        }
    }

    private fun createHiddenWebView(): WebView =
        WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = true
            settings.textZoom = 100
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            // Rendu 2× : le viewport CSS reste 794×1123 (une page paged.js),
            // la rasterisation sort en 192 dpi.
            setInitialScale(RENDER_SCALE)
            setBackgroundColor(Color.WHITE)
        }

    /** Charge le document et attend la fin du rendu, avec plafond de sécurité. */
    private suspend fun awaitPageReady(
        webView: WebView,
        sourceHtml: File,
    ) {
        val loaded = CompletableDeferred<Unit>()
        // Même confinement que l'aperçu : le HTML du document est non fiable.
        val sandboxRoots =
            listOfNotNull(sourceHtml.parentFile, File(appContext.filesDir, "quarkdown-install"))
        webView.webViewClient =
            object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val url = request?.url?.toString() ?: return null
                    return if (WebViewSandbox.isAllowed(url, sandboxRoots)) null else WebViewSandbox.blocked()
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val url = request?.url?.toString() ?: return true
                    return !WebViewSandbox.isAllowed(url, sandboxRoots)
                }

                override fun onPageFinished(
                    view: WebView?,
                    url: String?,
                ) {
                    if (!loaded.isCompleted) loaded.complete(Unit)
                }
            }
        webView.loadUrl("file://${sourceHtml.absolutePath}")
        withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) { loaded.await() }
            ?: throw PdfExportException(appContext.getString(R.string.pdf_load_timeout))

        // Attend la pagination paged.js et le chargement des polices embarquées.
        awaitRenderReady { evaluateBoolean(webView, READY_CHECK_JS) }
    }

    /**
     * Attend que [isReady] rapporte la fin du rendu (paged.js + polices), en
     * sondant toutes les [RENDER_POLL_INTERVAL_MS].
     *
     * Lève [PdfExportException] si le délai expire sans signal de fin : dans ce
     * cas la pagination serait partielle, et un PDF silencieusement incomplet
     * est pire qu'une erreur explicite (aligné sur le timeout de chargement page).
     *
     * @param timeoutMs plafond d'attente, surchargé dans les tests unitaires.
     * @param isReady test de complétion, isolé de la WebView pour testabilité.
     * @throws PdfExportException si [timeoutMs] s'écoule avant que [isReady] soit vrai.
     */
    internal suspend fun awaitRenderReady(
        timeoutMs: Long = RENDER_TIMEOUT_MS,
        isReady: suspend () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isReady()) return
            delay(RENDER_POLL_INTERVAL_MS)
        }
        throw PdfExportException(appContext.getString(R.string.pdf_render_timeout))
    }

    private suspend fun evaluateBoolean(
        webView: WebView,
        script: String,
    ): Boolean {
        val result = CompletableDeferred<String>()
        webView.evaluateJavascript(script) { value -> result.complete(value ?: "false") }
        return withTimeoutOrNull(EVALUATE_TIMEOUT_MS) { result.await() } == "true"
    }

    /** Découpe le contenu de la WebView en bandes A4 et les écrit dans [destination]. */
    private suspend fun renderPdf(
        webView: WebView,
        destination: Uri,
    ) {
        webView.measure(
            View.MeasureSpec.makeMeasureSpec(BAND_WIDTH_PX, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(BAND_HEIGHT_PX, View.MeasureSpec.EXACTLY),
        )
        webView.layout(0, 0, BAND_WIDTH_PX, BAND_HEIGHT_PX)

        val contentHeightCss = webView.contentHeight.coerceAtLeast(1)
        val totalHeightPx =
            ceil(contentHeightCss * RENDER_SCALE.toDouble())
                .toInt()
                .coerceAtLeast(BAND_HEIGHT_PX)
        val pageCount = (totalHeightPx + BAND_HEIGHT_PX - 1) / BAND_HEIGHT_PX
        if (pageCount > MAX_PAGES) {
            throw PdfExportException(
                appContext.getString(R.string.pdf_too_long, pageCount, MAX_PAGES),
            )
        }

        val document = PdfDocument()
        try {
            for (index in 0 until pageCount) {
                val pageInfo =
                    PdfDocument.PageInfo
                        .Builder(PDF_PAGE_WIDTH_PT, PDF_PAGE_HEIGHT_PT, index + 1)
                        .create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas
                canvas.save()
                // Échelle device→points A4, puis crop de la bande verticale.
                canvas.scale(
                    PDF_PAGE_WIDTH_PT.toFloat() / BAND_WIDTH_PX,
                    PDF_PAGE_HEIGHT_PT.toFloat() / BAND_HEIGHT_PX,
                )
                canvas.translate(0f, (-index * BAND_HEIGHT_PX).toFloat())
                webView.draw(canvas)
                canvas.restore()
                document.finishPage(page)
            }

            // L'écriture du PDF ne dépend pas de la WebView : la sortir du thread
            // principal évite un ANR sur un document long (jusqu'à MAX_PAGES).
            withContext(Dispatchers.IO) {
                val descriptor =
                    appContext.contentResolver.openFileDescriptor(destination, "w")
                        ?: throw PdfExportException(
                            appContext.getString(R.string.pdf_destination_unavailable),
                        )
                descriptor.use { document.writeTo(FileOutputStream(it.fileDescriptor)) }
            }
        } catch (e: PdfExportException) {
            throw e
        } catch (e: Exception) {
            throw PdfExportException(appContext.getString(R.string.pdf_write_failed, e.message ?: e), e)
        } finally {
            document.close()
        }
    }

    companion object {
        /** Zoom du viewport : 2× la taille CSS A4 de paged.js → raster 192 dpi. */
        private const val RENDER_SCALE = 2

        /** Bande verticale dessinée par page PDF, en pixels device. */
        private val BAND_WIDTH_PX = 794 * RENDER_SCALE
        private val BAND_HEIGHT_PX = 1123 * RENDER_SCALE

        /** Taille d'une page A4 en points PostScript (1/72 pouce). */
        private const val PDF_PAGE_WIDTH_PT = 595
        private const val PDF_PAGE_HEIGHT_PT = 842

        /**
         * Plafond de pages A4 par export : au-delà, le [PdfDocument] risque de
         * saturer la mémoire (chaque page est une bande 1588×2246 px rasterisée).
         */
        private const val MAX_PAGES = 300

        private const val PAGE_LOAD_TIMEOUT_MS = 30_000L
        private const val RENDER_TIMEOUT_MS = 15_000L
        private const val RENDER_POLL_INTERVAL_MS = 250L
        private const val EVALUATE_TIMEOUT_MS = 5_000L

        /** paged.js terminé (ou absent) et polices chargées. */
        private val READY_CHECK_JS =
            """
            (function() {
              var fontsReady = !document.fonts || document.fonts.status === 'loaded';
              var pagedReady = !window.isReady || window.isReady();
              return fontsReady && pagedReady;
            })()
            """.trimIndent()
    }
}
