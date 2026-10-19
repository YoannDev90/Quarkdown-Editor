package dev.quarkdown.editor.android.lsp

import com.quarkdown.lsp.tokenizer.FunctionCallToken
import com.quarkdown.lsp.tokenizer.FunctionCallTokenizer
import com.quarkdown.lsp.tokenizer.getAtSourceIndex
import com.quarkdown.lsp.tokenizer.getTokenAtSourceIndex
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.SymbolKind

/**
 * Navigation intra-document : `textDocument/definition` et
 * `textDocument/documentSymbol` calculés localement sur le texte brut.
 *
 * Le serveur Quarkdown embarqué (v2.6.4) n'implémente ni `definition` ni
 * `documentSymbol` (les méthodes par défaut de
 * [org.eclipse.lsp4j.services.TextDocumentService] lèvent
 * `UnsupportedOperationException`) : cet objet constitue le repli client,
 * sans serveur ni transport.
 *
 * Conventions LSP : positions 0-based, colonnes UTF-16 (identiques aux
 * offsets Compose/Java), via [QdLanguageService.positionAt]/[QdLanguageService.offsetAt].
 */
object DocumentNavigator {
    /** Référence d'ancre markdown : `](#id)`. */
    private val ANCHOR_REFERENCE = Regex("""\]\(#([A-Za-z0-9_\-]+)\)""")

    /** Titre ATX : `#`…`######` suivis du contenu. */
    private val ATX_HEADING = Regex("""^(#{1,6})[ \t]+(.+?)\s*$""")

    /** Identifiant personnalisé de titre : `{#id}` en fin de ligne. */
    private val CUSTOM_ID = Regex("""\{#([A-Za-z0-9_\-]+)\}\s*$""")

    /**
     * Définitions intra-document pour la position [cursorOffset] :
     * - sur une référence d'ancre `](#id)` → titres portant cet id
     *   (id personnalisé `{#id}` ou slug du contenu) ;
     * - sur le nom d'un appel de fonction `.name` → ses autres occurrences.
     *
     * Seules les cibles du document courant sont retournées (Quarkdown est
     * mono-fichier côté éditeur ; les fonctions stdlib n'ont pas de Location).
     */
    fun definitions(
        text: String,
        documentUri: String,
        cursorOffset: Int,
    ): List<Location> {
        val cursor = cursorOffset.coerceIn(0, text.length)
        headingDefinitions(text).let { definitions ->
            for (reference in ANCHOR_REFERENCE.findAll(text)) {
                val idGroup = reference.groups[1] ?: continue
                // Le curseur peut se trouver juste après le mot (position LSP de fin).
                if (cursor < idGroup.range.first || cursor > idGroup.range.last + 1) continue
                val matches = definitions.filter { it.id == idGroup.value }
                if (matches.isNotEmpty()) return matches.map { it.toLocation(documentUri, text) }
            }
        }
        return functionCallOccurrences(text, documentUri, cursor)
    }

    /**
     * Symboles du document : titres ATX ([SymbolKind.Namespace]) et appels de
     * fonction `.name` ([SymbolKind.Function]), triés par offset croissant.
     */
    fun symbols(text: String): List<DocumentSymbol> {
        val collected = mutableListOf<Pair<Int, DocumentSymbol>>()

        forEachLine(text) { lineStart, lineEnd ->
            val line = text.substring(lineStart, lineEnd)
            val match = ATX_HEADING.find(line) ?: return@forEachLine
            val contentGroup = match.groups[2] ?: return@forEachLine
            val content = contentGroup.value
            val customId = CUSTOM_ID.find(content)
            val name = (customId?.let { content.removeRange(it.range) } ?: content).trim()
            if (name.isEmpty()) return@forEachLine
            val contentStart = lineStart + contentGroup.range.first
            val contentEnd = lineStart + contentGroup.range.last + 1
            collected += lineStart to
                DocumentSymbol().apply {
                    this.name = name
                    kind = SymbolKind.Namespace
                    range = rangeOf(text, lineStart, lineEnd)
                    selectionRange = rangeOf(text, contentStart, contentEnd)
                }
        }

        for (call in functionCalls(text)) {
            val nameToken =
                call.tokens.firstOrNull { it.type == FunctionCallToken.Type.FUNCTION_NAME } ?: continue
            collected += nameToken.range.first to
                DocumentSymbol().apply {
                    name = ".${nameToken.lexeme}"
                    kind = SymbolKind.Function
                    range = rangeOf(text, call.range.first, call.range.last)
                    selectionRange = rangeOf(text, nameToken.range.first, nameToken.range.last)
                }
        }

        return collected.sortedBy { it.first }.map { it.second }
    }

    /** Titres ATX du document, indexés par id (personnalisé ou slug du contenu). */
    private data class HeadingDefinition(
        val id: String,
        val start: Int,
        val end: Int,
    ) {
        fun toLocation(
            documentUri: String,
            text: String,
        ): Location = Location(documentUri, rangeOf(text, start, end))
    }

    private fun headingDefinitions(text: String): List<HeadingDefinition> {
        val definitions = mutableListOf<HeadingDefinition>()
        forEachLine(text) { lineStart, lineEnd ->
            val line = text.substring(lineStart, lineEnd)
            val match = ATX_HEADING.find(line) ?: return@forEachLine
            val content = match.groups[2]?.value.orEmpty()
            val customId = CUSTOM_ID.find(content)
            val id =
                customId?.groups?.get(1)?.value
                    ?: slugify((customId?.let { content.removeRange(it.range) } ?: content))
            if (id.isNotEmpty()) definitions += HeadingDefinition(id, lineStart, lineEnd)
        }
        return definitions
    }

    /** Autres occurrences de la fonction nommée sous le curseur. */
    private fun functionCallOccurrences(
        text: String,
        documentUri: String,
        cursor: Int,
    ): List<Location> {
        val calls = functionCalls(text)
        val under = calls.getAtSourceIndex(cursor) ?: return emptyList()
        val nameToken =
            under.getTokenAtSourceIndex(cursor)?.takeIf { it.type == FunctionCallToken.Type.FUNCTION_NAME }
                ?: return emptyList()
        val name = nameToken.lexeme
        return calls
            .filter { call -> cursor !in call.range }
            .mapNotNull { call ->
                val token =
                    call.tokens.firstOrNull {
                        it.type == FunctionCallToken.Type.FUNCTION_NAME && it.lexeme == name
                    } ?: return@mapNotNull null
                Location(documentUri, rangeOf(text, token.range.first, token.range.last))
            }
    }

    /** Tokenizer Quarkdown, isolé derrière `runCatching` (lexer sur texte arbitraire). */
    private fun functionCalls(text: String) = runCatching { FunctionCallTokenizer().getFunctionCalls(text) }.getOrDefault(emptyList())

    /** Slug de titre déduit du contenu, à la GitHub : minuscules, espaces → `-`. */
    private fun slugify(content: String): String =
        content
            .replace(Regex("""[`*\[\]#()]"""), "")
            .trim()
            .lowercase()
            .replace(Regex("""\s+"""), "-")

    /** Parcourt chaque ligne de [text] avec ses offsets UTF-16 `[start, end)` (fin = `\n` exclus). */
    private inline fun forEachLine(
        text: String,
        action: (start: Int, end: Int) -> Unit,
    ) {
        var start = 0
        while (start <= text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            action(start, end)
            if (end >= text.length) break
            start = end + 1
        }
    }

    private fun rangeOf(
        text: String,
        start: Int,
        end: Int,
    ): Range = Range(QdLanguageService.positionAt(text, start), QdLanguageService.positionAt(text, end))
}
