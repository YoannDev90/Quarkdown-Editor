package com.quarkdown.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File

private const val PREVIEW_DEBOUNCE_MS = 400L

private val homeDir = File(System.getProperty("user.home") ?: ".")

fun main() =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Quarkdown",
            state = rememberWindowState(width = 1120.dp, height = 720.dp),
        ) {
            MaterialTheme {
                QuarkdownApp()
            }
        }
    }

private val sampleDocument =
    """
    # Titre

    Texte **gras** et *italique*.

    - element un
    - element deux

    ```kotlin
    val reponse = 42
    ```

    Formule : ${'$'} e^{i\pi} + 1 = 0 ${'$'}
    """.trimIndent()

@Composable
fun QuarkdownApp() {
    var source by remember { mutableStateOf(sampleDocument) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var previewVersion by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Pret") }

    val compiler =
        remember {
            QdCompiler(workingDirectory = File(homeDir, ".quarkdown/documents"))
        }
    val previewDir = remember { File(homeDir, ".quarkdown/preview") }

    LaunchedEffect(source) {
        delay(PREVIEW_DEBOUNCE_MS)
        status = "Compilation..."
        try {
            val html = compiler.compileToHtml(source, previewDir)
            previewUrl = html.toURI().toString()
            previewVersion += 1
            status = "Apercu a jour"
        } catch (e: CancellationException) {
            throw e
        } catch (e: QdCompilationException) {
            status = e.userMessage
        } catch (e: Throwable) {
            status = e.message ?: e::class.java.simpleName
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Document",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                TextField(
                    value = source,
                    onValueChange = { source = it },
                    modifier = Modifier.fillMaxSize(),
                    textStyle =
                        TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                )
            }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text(
                        text = "Apercu",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.End,
                    )
                }
                val url = previewUrl
                if (url != null) {
                    HtmlPreview(
                        url = url,
                        version = previewVersion,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
