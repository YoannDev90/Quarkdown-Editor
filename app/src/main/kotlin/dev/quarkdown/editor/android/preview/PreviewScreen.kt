package dev.quarkdown.editor.android.preview

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.export.HtmlExportException
import dev.quarkdown.editor.android.export.HtmlExporter
import dev.quarkdown.editor.android.export.PdfExportException
import dev.quarkdown.editor.android.export.PdfExporter
import dev.quarkdown.editor.android.export.PdfOpenException
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File

/**
 * Affiche la compilation Quarkdown dans une WebView.
 *
 * La WebView reste en composition pendant toute la vie de l'écran : seules les couches
 * de chargement / erreur sont affichées par-dessus, ce qui évite de recréer la WebView
 * à chaque recompilation.
 */
@Composable
fun PreviewScreen(
    state: PreviewState,
    modifier: Modifier = Modifier,
    scrollMemory: PreviewScrollMemory = remember { PreviewScrollMemory() },
    syncSection: Int? = null,
    onHeadingClick: ((Int) -> Unit)? = null,
) {
    val content = state as? PreviewState.Content
    var loadedVersion by remember { mutableLongStateOf(-1L) }
    var headings by remember { mutableStateOf<List<TocEntry>>(emptyList()) }
    var zoomPercent by remember { mutableIntStateOf(100) }
    var appliedZoom by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // Dernière section suivie : évite de re-scroller sur chaque recomposition
    // et préserve le scroll mémorisé à l'ouverture.
    var lastSyncedSection by remember { mutableIntStateOf(syncSection ?: Int.MIN_VALUE) }
    val currentOnHeadingClick = rememberUpdatedState(onHeadingClick)
    val headingBridge = remember { HeadingClickBridge { currentOnHeadingClick.value } }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Résolus à la composition (LocalContext n'est pas configuration-aware
    // pour les ressources, cf. lint LocalContextGetResourceValueCall).
    val pdfSavedMessage = stringResource(R.string.preview_pdf_saved)
    val pdfOpenFailedMessage = stringResource(R.string.preview_pdf_open_failed)
    val pdfExportFailedMessage = stringResource(R.string.preview_pdf_export_failed)
    val shareFailedMessage = stringResource(R.string.preview_share_failed)
    // Dossiers que la WebView peut lire : le bac à sable bloque le reste du
    // stockage applicatif (voir WebViewSandbox).
    val sandboxRoots = remember { SandboxRoots() }
    // Exporters stateless (contexte applicatif) : instanciés une fois par composition.
    val htmlExporter = remember(context) { HtmlExporter(context) }
    val pdfExporter = remember(context) { PdfExporter(context) }
    // Choix de l'emplacement de sauvegarde du PDF (SAF), déclaré hors des callbacks
    // pour rester au niveau composition.
    val pdfLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf"),
        ) { uri ->
            val file = content?.htmlFile
            if (uri != null && file != null) {
                scope.launch {
                    runCatching { pdfExporter.exportPdf(file, uri) }
                        .onSuccess {
                            Toast.makeText(context, pdfSavedMessage, Toast.LENGTH_SHORT).show()
                            // Lecture dans le lecteur système : voir PdfExporter.openPdf.
                            runCatching { pdfExporter.openPdf(uri) }
                                .onFailure { e ->
                                    val message = (e as? PdfOpenException)?.userMessage ?: pdfOpenFailedMessage
                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                }
                        }.onFailure { e ->
                            val message = (e as? PdfExportException)?.userMessage ?: pdfExportFailedMessage
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                }
            }
        }

    // Curseur → aperçu : ne défile que sur un changement de section.
    LaunchedEffect(syncSection, headings, content?.version) {
        val section = syncSection ?: return@LaunchedEffect
        if (section == lastSyncedSection || content == null) return@LaunchedEffect
        val target = headings.getOrNull(section) ?: return@LaunchedEffect
        lastSyncedSection = section
        webView?.evaluateJavascript(scrollToHeadingJs(target.id), null)
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                createWebView(
                    context = context,
                    scrollMemory = scrollMemory,
                    sandboxRoots = { sandboxRoots.value },
                    zoomPercent = { zoomPercent },
                    onHeadings = { headings = it },
                    headingBridge = headingBridge,
                )
            },
            update = { webViewInstance ->
                webView = webViewInstance
                if (appliedZoom != zoomPercent) {
                    appliedZoom = zoomPercent
                    webViewInstance.evaluateJavascript(zoomJs(zoomPercent), null)
                }
                if (content != null) {
                    sandboxRoots.value =
                        listOfNotNull(
                            content.htmlFile.parentFile,
                            File(context.filesDir, "quarkdown-install"),
                        )
                }
                if (content != null && loadedVersion != content.version) {
                    // Mémorise le scroll de la page affichée avant de recharger,
                    // pour le restaurer une fois la nouvelle version rendue.
                    if (loadedVersion != -1L) {
                        scrollMemory.x = webViewInstance.scrollX
                        scrollMemory.y = webViewInstance.scrollY
                    }
                    loadedVersion = content.version
                    webViewInstance.loadUrl(content.url)
                }
            },
            onRelease = { webView ->
                scrollMemory.x = webView.scrollX
                scrollMemory.y = webView.scrollY
            },
        )

        when (state) {
            PreviewState.Idle ->
                CenteredOverlay {
                    Text(
                        text = stringResource(R.string.preview_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

            // Le spinner n'apparaît qu'avant le premier rendu : pendant une
            // recompilation, l'ancien contenu reste affiché (pas de flash blanc).
            PreviewState.Loading ->
                if (loadedVersion < 0) {
                    CenteredOverlay {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ),
                        ) {
                            CircularProgressIndicator(
                                modifier =
                                    Modifier
                                        .padding(20.dp)
                                        .size(32.dp),
                                strokeWidth = 3.dp,
                            )
                        }
                    }
                }

            is PreviewState.Error ->
                CenteredOverlay {
                    Card(
                        modifier = Modifier.padding(24.dp),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                    ) {
                        Text(
                            text = state.message,
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Start,
                        )
                    }
                }

            is PreviewState.Content -> Unit
        }

        PreviewControls(
            headings = headings,
            zoomPercent = zoomPercent,
            onZoomIn = { zoomPercent = (zoomPercent + ZOOM_STEP).coerceAtMost(ZOOM_MAX) },
            onZoomOut = { zoomPercent = (zoomPercent - ZOOM_STEP).coerceAtLeast(ZOOM_MIN) },
            onHeadingSelected = { entry ->
                webView?.evaluateJavascript(scrollToHeadingJs(entry.id), null)
            },
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .zIndex(10f),
        )

        ExportToolbar(
            enabled = content != null,
            onShare = {
                val file = content?.htmlFile ?: return@ExportToolbar
                scope.launch {
                    runCatching { htmlExporter.shareHtml(file) }
                        .onFailure { e ->
                            val message = (e as? HtmlExportException)?.userMessage ?: shareFailedMessage
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                }
            },
            onExportPdf = {
                if (content == null) return@ExportToolbar
                pdfLauncher.launch("quarkdown.pdf")
            },
            onPrint = {
                val view = webView ?: return@ExportToolbar
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                printManager?.print(
                    "Quarkdown",
                    view.createPrintDocumentAdapter("Quarkdown"),
                    PrintAttributes.Builder().build(),
                )
            },
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .zIndex(10f),
        )
    }
}

/**
 * Barre d'outils d'export de l'aperçu : partage HTML et export PDF.
 *
 * Les boutons sont désactivés tant qu'aucun document n'est compilé.
 */
@Composable
private fun ExportToolbar(
    enabled: Boolean,
    onShare: () -> Unit,
    onExportPdf: () -> Unit,
    onPrint: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onShare,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_share),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            TextButton(
                onClick = onExportPdf,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.label_pdf),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            TextButton(
                onClick = onPrint,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_print),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun CenteredOverlay(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private fun createWebView(
    context: Context,
    scrollMemory: PreviewScrollMemory,
    sandboxRoots: () -> List<File>,
    zoomPercent: () -> Int,
    onHeadings: (List<TocEntry>) -> Unit,
    headingBridge: HeadingClickBridge,
): WebView =
    WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        // Les ressources (lib/theme/script) sont des liens symboliques dans le
        // même dossier : les sous-resources file:// doivent rester accessibles.
        // La lecture reste confinée aux dossiers du bac à sable (WebViewSandbox).
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        addJavascriptInterface(headingBridge, "QdEditor")
        webViewClient = PreviewWebViewClient(scrollMemory, sandboxRoots, zoomPercent, onHeadings)
        // Inspection possible via chrome://inspect, mais seulement en debug.
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }

/**
 * Client WebView de l'aperçu : confina les lectures au bac à sable, bloque la
 * navigation vers d'autres origines, corrige l'alignement des pages paged.js
 * (voir [MOBILE_PAGED_FIX_JS]) et restaure la position de scroll mémorisée une
 * fois le document finalisé (`window.isReady()`).
 */
private class PreviewWebViewClient(
    private val scrollMemory: PreviewScrollMemory,
    private val sandboxRoots: () -> List<File>,
    private val zoomPercent: () -> Int,
    private val onHeadings: (List<TocEntry>) -> Unit,
) : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
        return if (WebViewSandbox.isAllowed(url, sandboxRoots())) null else WebViewSandbox.blocked()
    }

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean {
        val url = request?.url?.toString() ?: return true
        return !WebViewSandbox.isAllowed(url, sandboxRoots())
    }

    override fun onPageFinished(
        view: WebView?,
        url: String?,
    ) {
        super.onPageFinished(view, url)
        view?.evaluateJavascript(MOBILE_PAGED_FIX_JS, null)
        view?.evaluateJavascript(zoomJs(zoomPercent()), null)
        view?.evaluateJavascript(HEADINGS_JS) { raw ->
            onHeadings(parseHeadings(raw))
            // Titre cliqué → l'éditeur saute à la ligne du titre.
            view.evaluateJavascript(HEADING_HOOKS_JS, null)
        }
        view?.evaluateJavascript(restoreScrollJs(scrollMemory), null)
    }
}

/**
 * Dernière position de scroll de l'aperçu.
 *
 * Survit aux recompilations (même WebView) et aux bascules éditeur/aperçu
 * (instance portée par [androidx.compose.runtime.remember] au niveau de l'app).
 */
class PreviewScrollMemory {
    var x: Int = 0
    var y: Int = 0
}

/*
 * Correctifs injectés dans les documents compilés.
 *
 * Les documents paged (A4, ~794px) sont centrés par `.pagedjs_pages { align-items: center }`.
 * Sur un écran de téléphone, la page déborde alors de part et d'autre, et la zone
 * qui déborche à gauche est inatteignable au scroll (scrollX ne devient pas négatif) :
 * la marge gauche du document disparaît. `safe center` garde le centrage quand la
 * page tient, et se cale à gauche sinon ; l'ancien WebView sans support de `safe`
 * bascule en `flex-start`.
 */
private const val MOBILE_PAGED_FIX_JS = """
(function() {
  if (document.getElementById('qd-android-fix')) return;
  var s = document.createElement('style');
  s.id = 'qd-android-fix';
  s.textContent =
    'body.quarkdown.quarkdown-paged .pagedjs_pages { align-items: safe center !important; }' +
    '@supports not (align-items: safe center) {' +
    '  body.quarkdown.quarkdown-paged .pagedjs_pages { align-items: flex-start !important; }' +
    '}';
  document.head.appendChild(s);
})();
"""

/**
 * Restaure la position de scroll mémorisée, une fois paged.js terminé si possible
 * (`window.isReady()`), avec un plafond à 5 s pour les documents sans ce signal.
 */
private fun restoreScrollJs(memory: PreviewScrollMemory): String =
    if (memory.x == 0 && memory.y == 0) {
        "true"
    } else {
        """
        (function(x, y) {
          function restore() { window.scrollTo(x, y); }
          if (window.isReady && window.isReady()) { restore(); return; }
          var attempts = 0;
          var timer = setInterval(function() {
            if ((window.isReady && window.isReady()) || ++attempts > 50) {
              clearInterval(timer);
              restore();
            }
          }, 100);
        })(${memory.x}, ${memory.y});
        """.trimIndent()
    }

/** Entrée du sommaire extraite du document rendu. */
internal data class TocEntry(
    val level: Int,
    val text: String,
    val id: String,
)

internal const val ZOOM_MIN = 50
internal const val ZOOM_MAX = 300
internal const val ZOOM_STEP = 25

/**
 * Barre flottante de l'aperçu : sommaire des titres et zoom.
 *
 * Le sommaire est extrait du DOM après chaque rendu ([HEADINGS_JS]) et un tap
 * fait défiler la page jusqu'au titre correspondant.
 */
@Composable
private fun PreviewControls(
    headings: List<TocEntry>,
    zoomPercent: Int,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onHeadingSelected: (TocEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val zoomInLabel = stringResource(R.string.preview_zoom_in)
    val zoomOutLabel = stringResource(R.string.preview_zoom_out)

    Box(modifier = modifier) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TextButton(
                    onClick = { expanded = true },
                    enabled = headings.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.preview_toc),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                TextButton(onClick = onZoomOut, enabled = zoomPercent > ZOOM_MIN) {
                    Text(
                        text = "−",
                        modifier = Modifier.semantics { contentDescription = zoomOutLabel },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = "$zoomPercent %",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onZoomIn, enabled = zoomPercent < ZOOM_MAX) {
                    Text(
                        text = "+",
                        modifier = Modifier.semantics { contentDescription = zoomInLabel },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            headings.forEach { heading ->
                DropdownMenuItem(
                    text = { Text(headingLabel(heading)) },
                    onClick = {
                        expanded = false
                        onHeadingSelected(heading)
                    },
                )
            }
        }
    }
}

/** Indente un titre selon son niveau pour refléter la hiérarchie du document. */
internal fun headingLabel(heading: TocEntry): String = "    ".repeat((heading.level - 1).coerceIn(0, 5)) + heading.text

/** JS renvoyant les titres du document rendu sous forme de tableau JSON. */
internal const val HEADINGS_JS = """
(function() {
  var hs = Array.prototype.slice.call(document.querySelectorAll('h1,h2,h3,h4,h5,h6'));
  return hs.map(function(h, i) {
    if (!h.id) h.id = 'qd-h-' + i;
    return { level: parseInt(h.tagName.substring(1), 10), text: (h.textContent || '').trim(), id: h.id };
  }).filter(function(h) { return h.text.length > 0; });
})();
"""

/** Relais `window.QdEditor.onHeading` → clic Compose sur un titre. */
private class HeadingClickBridge(
    private val current: () -> ((Int) -> Unit)?,
) {
    @JavascriptInterface
    fun onHeading(index: Int) {
        current()?.invoke(index)
    }
}

/** Installe les clics sur les titres rendus, relayés vers `QdEditor.onHeading`. */
internal const val HEADING_HOOKS_JS = """
(function() {
  if (window.__qdHooks) return;
  window.__qdHooks = true;
  var hs = document.querySelectorAll('h1,h2,h3,h4,h5,h6');
  Array.prototype.forEach.call(hs, function(h, i) {
    h.style.cursor = 'pointer';
    h.addEventListener('click', function() {
      if (window.QdEditor) window.QdEditor.onHeading(i);
    });
  });
})();
"""

/** Analyse la réponse de [HEADINGS_JS] ; liste vide si le JSON est inattendu. */
internal fun parseHeadings(raw: String?): List<TocEntry> {
    if (raw.isNullOrBlank() || raw == "null") return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val text = item.optString("text").trim()
                if (text.isEmpty()) continue
                add(
                    TocEntry(
                        level = item.optInt("level", 1).coerceIn(1, 6),
                        text = text,
                        id = item.optString("id"),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}

/** Applique le zoom CSS à la racine du document rendu. */
internal fun zoomJs(percent: Int): String = "document.documentElement.style.zoom='${percent / 100.0}';"

/** Fait défiler la page jusqu'au titre [id] (échappé pour rester dans le littéral JS). */
internal fun scrollToHeadingJs(id: String): String {
    val escaped = id.replace("\\", "\\\\").replace("'", "\\'")
    return "(function(){var el=document.getElementById('$escaped');" +
        "if(el){el.scrollIntoView({behavior:'smooth',block:'start'});}})();"
}
