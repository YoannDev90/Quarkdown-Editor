package com.quarkdown.android.preview

import android.content.Context
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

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
) {
    val content = state as? PreviewState.Content
    var loadedVersion by remember { mutableLongStateOf(-1L) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context -> createWebView(context) },
            update = { webView ->
                if (content != null && loadedVersion != content.version) {
                    loadedVersion = content.version
                    webView.loadUrl(content.url)
                }
            },
        )

        when (state) {
            PreviewState.Idle -> CenteredOverlay {
                Text(
                    text = "La preview s'affichera ici.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PreviewState.Loading -> CenteredOverlay {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(20.dp)
                            .size(32.dp),
                        strokeWidth = 3.dp,
                    )
                }
            }

            is PreviewState.Error -> CenteredOverlay {
                Card(
                    modifier = Modifier.padding(24.dp),
                    colors = CardDefaults.cardColors(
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

private fun createWebView(context: Context): WebView =
    WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        // Les ressources (lib/theme/script) sont des liens symboliques dans le
        // même dossier : les sous-resources file:// doivent rester accessibles.
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        // Inspection possible via chrome://inspect, mais seulement en debug.
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }
