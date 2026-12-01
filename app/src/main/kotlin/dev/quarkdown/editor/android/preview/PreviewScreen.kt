package dev.quarkdown.editor.android.preview

import android.content.Context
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
) {
    val content = state as? PreviewState.Content
    var loadedVersion by remember { mutableLongStateOf(-1L) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
                            Toast.makeText(context, context.getString(R.string.preview_pdf_saved), Toast.LENGTH_SHORT).show()
                            // Lecture dans le lecteur système : voir PdfExporter.openPdf.
                            runCatching { pdfExporter.openPdf(uri) }
                                .onFailure { e ->
                                    val message =
                                        (e as? PdfOpenException)?.userMessage
                                            ?: context.getString(R.string.preview_pdf_open_failed, e.message ?: e)
                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                }
                        }.onFailure { e ->
                            val message =
                                (e as? PdfExportException)?.userMessage
                                    ?: context.getString(R.string.preview_pdf_export_failed, e.message ?: e)
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                }
            }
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
            factory = { context -> createWebView(context, scrollMemory) { sandboxRoots.value } },
            update = { webView ->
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
                        scrollMemory.x = webView.scrollX
                        scrollMemory.y = webView.scrollY
                    }
                    loadedVersion = content.version
                    webView.loadUrl(content.url)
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

        ExportToolbar(
            enabled = content != null,
            onShare = {
                val file = content?.htmlFile ?: return@ExportToolbar
                scope.launch {
                    runCatching { htmlExporter.shareHtml(file) }
                        .onFailure { e ->
                            val message =
                                (e as? HtmlExportException)?.userMessage
                                    ?: context.getString(R.string.preview_share_failed, e.message ?: e)
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                }
            },
            onExportPdf = {
                if (content == null) return@ExportToolbar
                pdfLauncher.launch("quarkdown.pdf")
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
        webViewClient = PreviewWebViewClient(scrollMemory, sandboxRoots)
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
