package dev.quarkdown.editor.android.lsp

import com.quarkdown.lsp.QuarkdownLanguageServer
import dev.quarkdown.editor.platform.Logger
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DocumentOnTypeFormattingParams
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.FormattingOptions
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val TAG = "QdLsp"

/** Message remonté par le serveur (`window/showMessage` / `window/logMessage`). */
data class LspNotice(
    val type: MessageType,
    val message: String,
)

/**
 * Client LSP Android : reçoit les notifications du serveur embarqué
 * (pas de stdio / JSON-RPC, les appels sont directs) et les expose à l'UI.
 */
class AndroidLanguageClient : LanguageClient {
    private val _diagnostics = MutableStateFlow<Map<String, List<Diagnostic>>>(emptyMap())

    /** Diagnostics par URI de document. */
    val diagnostics: StateFlow<Map<String, List<Diagnostic>>> = _diagnostics.asStateFlow()

    private val _notices =
        MutableSharedFlow<LspNotice>(
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val notices: SharedFlow<LspNotice> = _notices.asSharedFlow()

    override fun telemetryEvent(obj: Any?) = Unit

    override fun publishDiagnostics(params: PublishDiagnosticsParams) {
        val uri = params.uri ?: return
        _diagnostics.update { it + (uri to (params.diagnostics ?: emptyList())) }
    }

    override fun showMessage(params: MessageParams) = emit(params, force = true)

    override fun logMessage(params: MessageParams) = emit(params, force = false)

    override fun showMessageRequest(params: ShowMessageRequestParams): CompletableFuture<MessageActionItem?> {
        showMessage(MessageParams(params.type, params.message))
        return CompletableFuture.completedFuture(null)
    }

    /**
     * @param force true pour `showMessage` (toujours affiché), false pour
     * `logMessage` : le serveur y loggue chaque opération (type `Log`),
     * seuls les avertissements/erreurs méritent une bannière UI.
     */
    private fun emit(
        params: MessageParams,
        force: Boolean,
    ) {
        val text = params.message ?: return
        when (params.type) {
            MessageType.Error -> Logger.e(TAG, text)
            MessageType.Warning -> Logger.w(TAG, text)
            else -> Logger.d(TAG, "[${params.type}] $text")
        }
        val notable = force || params.type == MessageType.Error || params.type == MessageType.Warning
        if (notable) _notices.tryEmit(LspNotice(params.type, text))
    }
}

/**
 * LSP Quarkdown embarqué in-process.
 *
 * Appels directs sur [org.eclipse.lsp4j.services.TextDocumentService] (aucun
 * transport) : sync **Full**, `didChange` calcule les diagnostics de façon
 * synchrone côté serveur → tous les appels doivent se faire hors du thread UI.
 */
class QdLanguageService internal constructor(
    quarkdownDirectory: File,
    private val executor: ExecutorService,
    documentUri: String,
) {
    private val client = AndroidLanguageClient()

    /**
     * `onExit` est un no-op : [QuarkdownLanguageServer.exit] finit par appeler
     * `System.exit()`, ce qui tuerait le processus Android.
     */
    private val server = QuarkdownLanguageServer(quarkdownDirectory, executor) {}

    private var version = 0
    private var opened = false

    /**
     * URI du document courant, suivie par le serveur (sync Full).
     * [var] : mise à jour par [reopen] lors d'un switch de document (SAF).
     */
    var documentUri: String = documentUri
        private set

    val diagnostics: StateFlow<Map<String, List<Diagnostic>>> get() = client.diagnostics
    val notices: SharedFlow<LspNotice> get() = client.notices

    fun initialize() {
        server.connect(client)
        server.initialize(InitializeParams())?.get(INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    @Synchronized
    fun didOpen(content: String) {
        val nextVersion = ++version
        val item =
            TextDocumentItem().apply {
                uri = documentUri
                languageId = "quarkdown"
                version = nextVersion
                text = content
            }
        server.textDocumentService.didOpen(DidOpenTextDocumentParams().apply { textDocument = item })
        opened = true
    }

    /** Sync **Full** : [content] remplace intégralement le texte du document. */
    @Synchronized
    fun didChange(content: String) {
        if (!opened) {
            didOpen(content)
            return
        }
        val nextVersion = ++version
        val params =
            DidChangeTextDocumentParams().apply {
                textDocument =
                    VersionedTextDocumentIdentifier().apply {
                        uri = documentUri
                        version = nextVersion
                    }
                contentChanges = listOf(TextDocumentContentChangeEvent(content))
            }
        server.textDocumentService.didChange(params)
    }

    @Synchronized
    fun didClose() {
        if (!opened) return
        opened = false
        server.textDocumentService.didClose(
            DidCloseTextDocumentParams().apply { textDocument = TextDocumentIdentifier(documentUri) },
        )
    }

    /** True si un document est ouvert côté serveur (`didOpen` sans `didClose`). */
    @Synchronized
    fun isOpened(): Boolean = opened

    /**
     * Change de document courant : `didClose` de l'ancienne URI (reset du flag
     * [opened], suppression côté serveur) puis bascule sur [newUri]. Le prochain
     * `didChange` rouvre automatiquement sur la nouvelle URI ([didChange]
     * auto-open). No-op si [newUri] est déjà l'URI courante.
     */
    @Synchronized
    fun reopen(newUri: String) {
        if (newUri == documentUri) return
        didClose()
        documentUri = newUri
        version = 0
    }

    fun completion(
        line: Int,
        character: Int,
    ): CompletableFuture<List<CompletionItem>> {
        val params = CompletionParams(TextDocumentIdentifier(documentUri), Position(line, character))
        val future =
            server.textDocumentService.completion(params)
                ?: return CompletableFuture.completedFuture(emptyList())
        return future.thenApply { either ->
            when {
                either == null -> emptyList()
                either.isLeft -> either.left ?: emptyList()
                else -> either.right?.items ?: emptyList()
            }
        }
    }

    fun hover(
        line: Int,
        character: Int,
    ): CompletableFuture<Hover?> {
        val params = HoverParams(TextDocumentIdentifier(documentUri), Position(line, character))
        return server.textDocumentService.hover(params)
            ?: CompletableFuture.completedFuture(null)
    }

    /**
     * `textDocument/definition`.
     *
     * Le serveur Quarkdown embarqué (v2.6.4) ne l'implémente pas : la méthode
     * par défaut de lsp4j lèvent `UnsupportedOperationException` de façon
     * **synchrone** (appel in-process, pas de dispatch JSON-RPC) — d'où le
     * `runCatching` sur l'invocation elle-même. Résultat : liste vide, jamais
     * d'erreur. Le repli client vit dans [DocumentNavigator].
     */
    fun definition(
        line: Int,
        character: Int,
    ): CompletableFuture<List<Location>> {
        val params = DefinitionParams(TextDocumentIdentifier(documentUri), Position(line, character))
        val future =
            runCatching { server.textDocumentService.definition(params) }.getOrNull()
                ?: return CompletableFuture.completedFuture(emptyList())
        return future.thenApply { either ->
            when {
                either == null -> emptyList()
                either.isLeft -> either.left?.toList() ?: emptyList()
                // LocationLink → Location équivalent (cible sélectionnable).
                else ->
                    either.right?.map { link ->
                        Location(link.targetUri, link.targetSelectionRange ?: link.targetRange)
                    } ?: emptyList()
            }
        }
    }

    /**
     * `textDocument/onTypeFormatting` : le serveur Quarkdown fournit les
     * édits d'indentation de continuation et de suppression de l'espace final
     * après une frappe (déclencheur `\n`).
     */
    fun onTypeFormatting(
        line: Int,
        character: Int,
        ch: String = "\n",
    ): CompletableFuture<List<TextEdit>> {
        val params =
            DocumentOnTypeFormattingParams(
                TextDocumentIdentifier(documentUri),
                FormattingOptions(4, true),
                Position(line, character),
                ch,
            )
        val future =
            runCatching { server.textDocumentService.onTypeFormatting(params) }.getOrNull()
                ?: return CompletableFuture.completedFuture(emptyList())
        return future.thenApply { edits -> edits?.filterNotNull() ?: emptyList() }
    }

    /**
     * `textDocument/documentSymbol`.
     *
     * Même garde que [definition] : le serveur ne l'implémente pas, la méthode
     * par défaut lsp4j lèverait `UnsupportedOperationException` de façon
     * synchrone. Seuls les `DocumentSymbol` (et non `SymbolInformation`) sont
     * conservés ; le serveur n'en émet de toute façon aucun aujourd'hui.
     */
    fun documentSymbols(): CompletableFuture<List<DocumentSymbol>> {
        val params = DocumentSymbolParams(TextDocumentIdentifier(documentUri))
        val future =
            runCatching { server.textDocumentService.documentSymbol(params) }.getOrNull()
                ?: return CompletableFuture.completedFuture(emptyList())
        return future.thenApply { list ->
            list?.mapNotNull { either ->
                when {
                    either == null -> null
                    either.isRight -> either.right
                    else -> null
                }
            } ?: emptyList()
        }
    }

    fun shutdown() {
        runCatching { server.shutdown()?.get(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            .onFailure { Logger.w(TAG, "Arrêt du LSP échoué", it) }
        // server.exit() n'est volontairement pas appelé (System.exit).
        didClose()
        executor.shutdown()
    }

    companion object {
        private const val INIT_TIMEOUT_SECONDS = 10L
        private const val SHUTDOWN_TIMEOUT_SECONDS = 3L

        fun createExecutor(): ExecutorService =
            Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "qd-lsp").apply { isDaemon = true }
            }

        /** Offset UTF-16 → position LSP (les offsets Compose/Java sont déjà du UTF-16). */
        fun positionAt(
            text: String,
            offset: Int,
        ): Position {
            val end = offset.coerceIn(0, text.length)
            var line = 0
            var lineStart = 0
            for (i in 0 until end) {
                if (text[i] == '\n') {
                    line++
                    lineStart = i + 1
                }
            }
            return Position(line, end - lineStart)
        }

        /** Position LSP (line/character UTF-16) → offset UTF-16. */
        fun offsetAt(
            text: String,
            line: Int,
            character: Int,
        ): Int {
            if (line < 0) return 0
            var lineStart = 0
            var currentLine = 0
            var i = 0
            while (i < text.length && currentLine < line) {
                if (text[i] == '\n') {
                    currentLine++
                    lineStart = i + 1
                }
                i++
            }
            if (currentLine < line) return text.length
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            return (lineStart + character.coerceAtLeast(0)).coerceAtMost(lineEnd)
        }
    }
}

/** Texte markdown/plaintext d'un `Hover`, ou null s'il est vide. */
fun Hover?.contentText(): String? {
    val contents = this?.contents ?: return null
    val builder = StringBuilder()
    if (contents.isLeft) {
        for (part in contents.left.orEmpty()) {
            val chunk =
                when {
                    part.isLeft -> part.left
                    else -> part.right?.value
                }
            if (chunk.isNullOrBlank()) continue
            if (builder.isNotEmpty()) builder.append("\n\n")
            builder.append(chunk)
        }
    } else {
        builder.append(contents.right?.value.orEmpty())
    }
    val text = builder.toString().trim()
    return text.ifEmpty { null }
}

/** Documentation markdown/plaintext d'un `CompletionItem`, ou null. */
fun CompletionItem.documentationText(): String? {
    val doc: Either<String, MarkupContent>? = this.documentation
    if (doc == null) return null
    val text =
        when {
            doc.isLeft -> doc.left
            else -> doc.right?.value
        }
    return text?.takeIf { it.isNotBlank() }
}
