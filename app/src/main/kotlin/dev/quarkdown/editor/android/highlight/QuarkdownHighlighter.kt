package dev.quarkdown.editor.android.highlight

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import dev.quarkdown.editor.android.treesitter.Native
import dev.quarkdown.editor.platform.Logger
import io.github.treesitter.ktreesitter.InputEdit
import io.github.treesitter.ktreesitter.Language
import io.github.treesitter.ktreesitter.Node
import io.github.treesitter.ktreesitter.Parser
import io.github.treesitter.ktreesitter.Point
import io.github.treesitter.ktreesitter.Query
import io.github.treesitter.ktreesitter.Tree

class QuarkdownHighlighter(
    context: Context,
) {
    private class Engine(
        val parser: Parser,
        val query: Query,
    )

    private data class Span(
        val startByte: Int,
        val endByte: Int,
        val capture: String,
        val order: Int,
    )

    private val blockEngine: Engine? =
        createEngine(context, BLOCK_QUERY_ASSET) {
            Native.quarkdownLanguage()
        }

    private val inlineEngine: Engine? =
        createEngine(context, INLINE_QUERY_ASSET) {
            Native.quarkdownInlineLanguage()
        }

    private var sourceText: String? = null
    private var blockTree: Tree? = null

    fun highlight(
        text: String,
        colors: ColorScheme,
    ): AnnotatedString {
        if (text.isEmpty() || text.length > MAX_LENGTH) return AnnotatedString(text)
        val block = blockEngine ?: return AnnotatedString(text)
        val inline = inlineEngine ?: return AnnotatedString(text)
        return try {
            val spans = collect(text, block, inline)
            build(text, spans, colors)
        } catch (e: Exception) {
            AnnotatedString(text)
        }
    }

    private fun createEngine(
        context: Context,
        asset: String,
        language: () -> Long,
    ): Engine? =
        try {
            val loaded = Language(language())
            val source =
                context.assets
                    .open(asset)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            Engine(Parser(loaded), Query(loaded, source))
        } catch (e: LinkageError) {
            // `System.loadLibrary`/`<clinit>` échouent en Error (ABI non
            // supportée, symbole manquant) : sans ce catch, l'éditeur crashait
            // au lieu de retomber sur le texte brut.
            logEngineFailure(asset, e)
            null
        } catch (e: Exception) {
            // A rejected query must stay visible: a null engine silently kills
            // every style in the editor (see the `#set!` capture-key incident).
            logEngineFailure(asset, e)
            null
        }

    private fun logEngineFailure(
        asset: String,
        error: Throwable,
    ) {
        Logger.e("QuarkdownHighlighter", "Failed to load query asset: $asset", error)
    }

    private fun collect(
        text: String,
        block: Engine,
        inline: Engine,
    ): List<Span> {
        val tree = parseBlock(text, block.parser)
        val root = tree.rootNode
        val blockSpans = querySpans(block.query, root, ORDER_BLOCK)

        val regions = ArrayList<Node>()
        collectRegions(root, regions)
        if (regions.isEmpty()) return blockSpans

        val bounds = boundaries(regions)
        val chars = mapBytes(text, bounds)
        val inlineSpans = ArrayList<Span>()
        for (region in regions) {
            val regionStart = region.startByte.toInt()
            val regionEnd = region.endByte.toInt()
            val start = lookup(bounds, chars, regionStart)
            val end = lookup(bounds, chars, regionEnd)
            if (start < 0 || end <= start || end > text.length) continue
            val fragment = text.substring(start, end)
            if (fragment.isEmpty()) continue
            val fragmentTree = inline.parser.parse(fragment)
            for (span in querySpans(inline.query, fragmentTree.rootNode, ORDER_INLINE)) {
                inlineSpans.add(
                    Span(
                        startByte = span.startByte + regionStart,
                        endByte = span.endByte + regionStart,
                        capture = span.capture,
                        order = ORDER_INLINE,
                    ),
                )
            }
        }
        return inlineSpans + blockSpans
    }

    private fun collectRegions(
        node: Node,
        out: MutableList<Node>,
    ) {
        if (node.type == TYPE_INLINE || node.type == TYPE_PIPE_TABLE_CELL) {
            out.add(node)
            return
        }
        for (child in node.namedChildren) collectRegions(child, out)
    }

    private fun querySpans(
        query: Query,
        node: Node,
        order: Int,
    ): List<Span> {
        val spans = ArrayList<Span>()
        val cursor = query(node)
        for (match in cursor.matches()) {
            for (capture in match.captures) {
                val start = capture.node.startByte.toInt()
                val end = capture.node.endByte.toInt()
                if (end > start) spans.add(Span(start, end, capture.name, order))
            }
        }
        return spans
    }

    private fun parseBlock(
        text: String,
        parser: Parser,
    ): Tree {
        val previousText = sourceText
        val previousTree = blockTree
        if (previousTree != null && previousText == text) return previousTree

        var old: Tree? = null
        if (previousTree != null && previousText != null) {
            previousTree.edit(editBetween(previousText, text))
            sourceText = text
            old = previousTree
        }
        return try {
            val tree = parser.parse(text, oldTree = old)
            blockTree = tree
            sourceText = text
            tree
        } catch (e: Exception) {
            blockTree = null
            sourceText = null
            throw e
        }
    }

    private fun editBetween(
        old: String,
        new: String,
    ): InputEdit {
        val maxPrefix = minOf(old.length, new.length)
        var prefix = 0
        while (prefix < maxPrefix && old[prefix] == new[prefix]) prefix++
        val maxSuffix = minOf(old.length - prefix, new.length - prefix)
        var suffix = 0
        while (suffix < maxSuffix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
        val oldEnd = old.length - suffix
        val newEnd = new.length - suffix
        return InputEdit(
            startByte = utf8Length(old, 0, prefix).toUInt(),
            oldEndByte = utf8Length(old, 0, oldEnd).toUInt(),
            newEndByte = utf8Length(new, 0, newEnd).toUInt(),
            startPoint = pointOf(old, prefix),
            oldEndPoint = pointOf(old, oldEnd),
            newEndPoint = pointOf(new, newEnd),
        )
    }

    private fun build(
        text: String,
        spans: List<Span>,
        colors: ColorScheme,
    ): AnnotatedString {
        val visible = dedupe(spans)
        if (visible.isEmpty()) return AnnotatedString(text)
        val ordered =
            visible.sortedWith(
                compareBy({ it.endByte - it.startByte }, { it.order }),
            )
        val bounds = IntArray(ordered.size * 2)
        ordered.forEachIndexed { index, span ->
            bounds[index * 2] = span.startByte
            bounds[index * 2 + 1] = span.endByte
        }
        val unique = bounds.distinct().sorted().toIntArray()
        val chars = mapBytes(text, unique)
        val builder = AnnotatedString.Builder(text)
        for (span in ordered) {
            val style = styleFor(span.capture, colors) ?: continue
            val start = lookup(unique, chars, span.startByte)
            val end = lookup(unique, chars, span.endByte)
            if (start < 0 || end <= start || end > text.length) continue
            builder.addStyle(style, start, end)
        }
        return builder.toAnnotatedString()
    }

    private fun dedupe(spans: List<Span>): List<Span> {
        val byRange = HashMap<Long, Span>()
        for (span in spans) {
            val key = (span.startByte.toLong() shl 32) or (span.endByte.toLong() and 0xffffffffL)
            val current = byRange[key]
            if (current == null || span.order < current.order) byRange[key] = span
        }
        return byRange.values.toList()
    }

    private fun boundaries(regions: List<Node>): IntArray {
        val bytes = IntArray(regions.size * 2)
        regions.forEachIndexed { index, region ->
            bytes[index * 2] = region.startByte.toInt()
            bytes[index * 2 + 1] = region.endByte.toInt()
        }
        return bytes.distinct().sorted().toIntArray()
    }

    private fun lookup(
        bounds: IntArray,
        chars: IntArray,
        byte: Int,
    ): Int {
        val index = bounds.binarySearch(byte)
        return if (index >= 0) chars[index] else -1
    }

    private fun mapBytes(
        text: String,
        bounds: IntArray,
    ): IntArray {
        val chars = IntArray(bounds.size)
        var target = 0
        var bytePos = 0
        var charPos = 0
        while (target < bounds.size) {
            val limit = bounds[target]
            while (bytePos < limit && charPos < text.length) {
                val current = text[charPos]
                if (Character.isHighSurrogate(current) &&
                    charPos + 1 < text.length &&
                    Character.isLowSurrogate(text[charPos + 1])
                ) {
                    bytePos += 4
                    charPos += 2
                } else {
                    bytePos += utf8Length(current)
                    charPos += 1
                }
            }
            chars[target] = charPos
            target++
        }
        return chars
    }

    private fun utf8Length(character: Char): Int =
        when {
            character.code < 0x80 -> 1
            character.code < 0x800 -> 2
            else -> 3
        }

    private fun utf8Length(
        text: String,
        from: Int,
        until: Int,
    ): Int {
        var total = 0
        var index = from
        while (index < until) {
            val current = text[index]
            if (Character.isHighSurrogate(current) &&
                index + 1 < until &&
                Character.isLowSurrogate(text[index + 1])
            ) {
                total += 4
                index += 2
            } else {
                total += utf8Length(current)
                index += 1
            }
        }
        return total
    }

    private fun pointOf(
        text: String,
        charIndex: Int,
    ): Point {
        var row = 0u
        var lineStart = 0
        var index = 0
        while (index < charIndex && index < text.length) {
            if (text[index] == '\n') {
                row++
                lineStart = index + 1
            }
            index++
        }
        var column = 0u
        index = lineStart
        while (index < charIndex && index < text.length) {
            val current = text[index]
            if (Character.isHighSurrogate(current) &&
                index + 1 < charIndex &&
                Character.isLowSurrogate(text[index + 1])
            ) {
                column += 4u
                index += 2
            } else {
                column += utf8Length(current).toUInt()
                index += 1
            }
        }
        return Point(row, column)
    }

    private fun styleFor(
        capture: String,
        colors: ColorScheme,
    ): SpanStyle? =
        when {
            capture == "markup.heading" ||
                capture.startsWith("markup.heading.") ||
                capture.startsWith("title.markup") ->
                SpanStyle(color = colors.primary, fontWeight = FontWeight.Bold)

            capture == "markup.raw" ||
                capture == "markup.raw.block" ||
                capture == "text.literal" ||
                capture == "text.literal.markup" ->
                SpanStyle(
                    color = colors.onSurfaceVariant,
                    background = colors.surfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )

            capture == "markup.italic" || capture == "emphasis.markup" ->
                SpanStyle(fontStyle = FontStyle.Italic)

            capture == "markup.strong" || capture == "emphasis.strong.markup" ->
                SpanStyle(fontWeight = FontWeight.Bold)

            capture == "markup.strikethrough" || capture == "strikethrough.markup" ->
                SpanStyle(textDecoration = TextDecoration.LineThrough)

            capture == "markup.link" ||
                capture == "markup.link.label" ||
                capture == "link_text.markup" ->
                SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)

            capture == "markup.link.url" || capture == "link_uri.markup" ->
                SpanStyle(color = colors.tertiary, textDecoration = TextDecoration.Underline)

            capture.startsWith("markup.list") || capture == "punctuation.list_marker.markup" ->
                SpanStyle(color = colors.secondary)

            capture == "markup.quote" ->
                SpanStyle(color = colors.onSurfaceVariant, fontStyle = FontStyle.Italic)

            capture == "punctuation.delimiter" ->
                SpanStyle(color = colors.onSurfaceVariant)

            capture.startsWith("punctuation.") ->
                SpanStyle(color = colors.tertiary)

            capture.startsWith("keyword") ->
                SpanStyle(color = colors.secondary, fontWeight = FontWeight.Bold)

            capture == "variable.member" ->
                SpanStyle(color = colors.secondary)

            capture == "number" || capture == "constant" ->
                SpanStyle(color = colors.tertiary)

            capture == "string.escape" || capture == "character.special" ->
                SpanStyle(color = colors.tertiary)

            capture == "label" ->
                SpanStyle(color = colors.secondary, fontFamily = FontFamily.Monospace)

            else -> null
        }

    private companion object {
        const val BLOCK_QUERY_ASSET = "queries/highlights.scm"
        const val INLINE_QUERY_ASSET = "queries/highlights_inline.scm"
        const val TYPE_INLINE = "inline"
        const val TYPE_PIPE_TABLE_CELL = "pipe_table_cell"
        const val MAX_LENGTH = 50_000
        const val ORDER_INLINE = 0
        const val ORDER_BLOCK = 1
    }
}
