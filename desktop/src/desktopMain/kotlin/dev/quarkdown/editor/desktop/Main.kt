package dev.quarkdown.editor.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.quarkdown.editor.platform.FileDocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val PREVIEW_DEBOUNCE_MS = 400L

private val homeDir = File(System.getProperty("user.home") ?: ".")

private val documentsDir = File(homeDir, ".quarkdown/documents")

/** Ressources du demo empaquetees dans le jar (chemins relatifs a `documents/`). */
private val DEMO_RESOURCES = listOf("demo/demo.qd", "demo/demo.txt", "demo/demo.csv", "demo/demo.bib")

/**
 * Installe `demo/demo.qd` (+ fichiers compagnons) comme document par defaut,
 * si aucun document n'existe encore (ou s'il est vide). Les fichiers sont extraits
 * cote a cote dans `~/.quarkdown/documents/` pour que les chemins relatifs du demo
 * (`.read`, `.csv`, `.bibliography`) restent valides. Meme mecanisme que l'app Android
 * (EditorViewModel.seedDemoIfNeeded).
 */
private fun seedDemoIfNeeded(documentFile: File) {
    if (documentFile.exists() && documentFile.length() > 0) return
    val directory = documentFile.parentFile ?: return
    for (resourcePath in DEMO_RESOURCES) {
        val target =
            File(
                directory,
                documentFile.name.takeIf { resourcePath.endsWith(".qd") }
                    ?: resourcePath.substringAfterLast('/'),
            )
        val input =
            Thread.currentThread().contextClassLoader.getResourceAsStream(resourcePath) ?: return
        input.use { source -> target.outputStream().use { output -> source.copyTo(output) } }
    }
}

/** Document ouvert au demarrage : le demo installe au premier lancement. */
private val initialDocument: File
    get() =
        documentsDir
            .apply { mkdirs() }
            .let { File(it, "document.qd") }
            .also { seedDemoIfNeeded(it) }

fun main() =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Quarkdown",
            state = rememberWindowState(width = 1120.dp, height = 720.dp),
        ) {
            MaterialTheme {
                QuarkdownApp(initialDocument = initialDocument)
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
fun QuarkdownApp(initialDocument: File) {
    var source by remember {
        mutableStateOf(
            runCatching {
                initialDocument.takeIf { it.exists() && it.length() > 0 }?.readText()
            }.getOrNull()
                ?: sampleDocument,
        )
    }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var previewVersion by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Pret") }
    var currentFile by remember { mutableStateOf<File?>(initialDocument.takeIf { it.exists() }) }

    val scope = rememberCoroutineScope()
    val store = remember { FileDocumentStore() }

    val compiler =
        remember(currentFile) {
            QdCompiler(workingDirectory = currentFile?.parentFile ?: File(homeDir, ".quarkdown/documents"))
        }
    val previewDir = remember { File(homeDir, ".quarkdown/preview") }

    val openDocument: () -> Unit = {
        scope.launch {
            try {
                val picked = chooseFile(ChooseMode.Open) ?: return@launch
                val text = store.readText(picked.toURI().toString())
                if (text == null) {
                    status = "Lecture impossible : ${picked.name}"
                } else {
                    source = text
                    currentFile = picked
                    store.saveCurrent(picked.toURI().toString(), picked.name)
                    status = "Ouvert : ${picked.name}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = "Echec de l'ouverture : ${e.message ?: e::class.java.simpleName}"
            }
        }
    }

    val saveDocument: () -> Unit = {
        scope.launch {
            try {
                val target =
                    currentFile
                        ?: chooseFile(ChooseMode.Save, suggestedName = "sans-titre.qd")
                        ?: return@launch
                store.writeText(target.toURI().toString(), source)
                if (target != currentFile) {
                    currentFile = target
                    store.saveCurrent(target.toURI().toString(), target.name)
                }
                status = "Enregistre : ${target.name}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = "Echec de l'enregistrement : ${e.message ?: e::class.java.simpleName}"
            }
        }
    }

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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Document",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = currentFile?.name ?: "Sans titre",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                        maxLines = 1,
                    )
                    TextButton(onClick = openDocument) { Text("Ouvrir") }
                    TextButton(onClick = saveDocument) { Text("Enregistrer") }
                }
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
