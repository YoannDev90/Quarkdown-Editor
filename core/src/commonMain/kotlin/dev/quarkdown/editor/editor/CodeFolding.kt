package dev.quarkdown.editor.editor

/**
 * Région repliable d'un document Quarkdown.
 *
 * Les offsets délimitent le texte **masqué** : [startOffset] est le début de
 * la ligne qui suit la ligne d'en-tête (ou de fence), [endOffset] le début de
 * la première ligne visible après la région.
 */
data class FoldRegion(
    val startLine: Int,
    val endLine: Int,
    val startOffset: Int,
    val endOffset: Int,
)

/**
 * Correspondance entre le texte source et le texte affiché.
 *
 * Un segment non replié a la même longueur des deux côtés ; un segment replié
 * remplace `origEnd - origStart` caractères par un marqueur court.
 */
data class FoldSegment(
    val origStart: Int,
    val origEnd: Int,
    val displayStart: Int,
    val displayEnd: Int,
    val collapsed: Boolean,
)

/** Texte affiché avec ses segments de correspondance vers le texte source. */
class FoldedText(
    val source: String,
    val display: String,
    val segments: List<FoldSegment>,
) {
    /** Vrai si au moins une région est effectivement repliée. */
    val hasCollapsed: Boolean get() = segments.any { it.collapsed }

    /** Offsets source → offsets affichés (mapping non strict dans un pli). */
    fun originalToTransformed(offset: Int): Int {
        if (offset <= 0) return 0
        for (segment in segments) {
            if (offset <= segment.origStart) return segment.displayStart
            if (offset < segment.origEnd) {
                return if (segment.collapsed) {
                    segment.displayEnd
                } else {
                    segment.displayStart + (offset - segment.origStart)
                }
            }
            if (offset == segment.origEnd) return segment.displayEnd
        }
        return display.length
    }

    /** Offsets affichés → offsets source (le marqueur pointe la fin du pli). */
    fun transformedToOriginal(offset: Int): Int {
        if (offset <= 0) return 0
        for (segment in segments) {
            if (offset < segment.displayStart) return segment.origStart
            if (offset < segment.displayEnd) {
                return if (segment.collapsed) {
                    segment.origEnd
                } else {
                    segment.origStart + (offset - segment.displayStart)
                }
            }
        }
        return source.length
    }
}

/**
 * Calcul des régions repliables : sections de titres (`#` à `######`) et blocs
 * de code délimités par des fences (``` ou ~~~).
 *
 * Une section de titre s'étend jusqu'à la ligne précédant le prochain titre de
 * niveau égal ou supérieur. Un bloc de code masque son contenu et sa fence de
 * fermeture ; la fence d'ouverture reste visible.
 */
object CodeFolding {
    /** Régions candidates, triées par ligne de début. */
    fun regions(text: String): List<FoldRegion> {
        if (text.isEmpty()) return emptyList()
        val starts = lineStarts(text)
        val lastLine = starts.lastIndex
        val candidates = ArrayList<FoldRegion>()

        val headings = ArrayList<Pair<Int, Int>>()
        for (line in 0..lastLine) {
            val content = lineContent(text, starts, line)
            headingLevel(content)?.let { headings += line to it }
            val fence = fenceAt(content)
            if (fence != null) {
                val closing = findClosingFence(text, starts, line + 1, lastLine, fence)
                if (closing != null && closing > line) {
                    candidates += regionOf(starts, text, line, closing)
                }
            }
        }

        headings.forEachIndexed { index, (line, level) ->
            val nextHeading =
                headings
                    .drop(index + 1)
                    .firstOrNull { it.second <= level }
                    ?.first
            val endLine = nextHeading?.minus(1) ?: lastLine
            if (endLine > line) candidates += regionOf(starts, text, line, endLine)
        }

        return candidates.sortedBy { it.startOffset }
    }

    /**
     * Replie les régions dont la ligne de début figure dans [foldedStartLines].
     *
     * Les régions qui se chevauchent sont ignorées à partir de la deuxième :
     * le tri par offset garde donc la section englobante.
     */
    fun folded(
        text: String,
        regions: List<FoldRegion>,
        foldedStartLines: Set<Int>,
        marker: String,
    ): FoldedText {
        val selected =
            regions
                .filter { it.startLine in foldedStartLines }
                .sortedBy { it.startOffset }
        val builder = StringBuilder()
        val segments = ArrayList<FoldSegment>()
        var sourceCursor = 0
        var displayCursor = 0

        for (region in selected) {
            if (region.startOffset < sourceCursor) continue
            if (region.startOffset >= region.endOffset) continue
            if (region.startOffset > sourceCursor) {
                val length = region.startOffset - sourceCursor
                builder.append(text, sourceCursor, region.startOffset)
                segments += FoldSegment(sourceCursor, region.startOffset, displayCursor, displayCursor + length, false)
                displayCursor += length
            }
            // Le marqueur garde la fin de ligne du dernier caractère masqué :
            // sans le "\n", la suite du document se collerait au marqueur.
            val piece = if (region.endOffset < text.length) "$marker\n" else marker
            builder.append(piece)
            segments += FoldSegment(region.startOffset, region.endOffset, displayCursor, displayCursor + piece.length, true)
            displayCursor += piece.length
            sourceCursor = region.endOffset
        }

        if (sourceCursor < text.length) {
            val length = text.length - sourceCursor
            builder.append(text, sourceCursor, text.length)
            segments += FoldSegment(sourceCursor, text.length, displayCursor, displayCursor + length, false)
        }

        return FoldedText(text, builder.toString(), segments)
    }

    private fun regionOf(
        starts: List<Int>,
        text: String,
        startLine: Int,
        endLine: Int,
    ): FoldRegion {
        val startOffset = starts.getOrElse(startLine + 1) { text.length }
        val endOffset = starts.getOrElse(endLine + 1) { text.length }
        return FoldRegion(startLine, endLine, startOffset, endOffset)
    }

    private fun lineStarts(text: String): List<Int> {
        val starts = ArrayList<Int>()
        starts += 0
        text.forEachIndexed { index, char -> if (char == '\n') starts += index + 1 }
        return starts
    }

    private fun lineContent(
        text: String,
        starts: List<Int>,
        line: Int,
    ): String {
        val start = starts[line]
        val end = starts.getOrElse(line + 1) { text.length + 1 } - 1
        return if (start <= end && start <= text.length) text.substring(start, end.coerceAtMost(text.length)) else ""
    }

    private fun headingLevel(content: String): Int? {
        val hashes = content.takeWhile { it == '#' }.length
        if (hashes !in 1..6) return null
        val rest = content.substring(hashes)
        return if (rest.isNotEmpty() && rest.first().isWhitespace()) hashes else null
    }

    private fun fenceAt(content: String): String? {
        val trimmed = content.trim()
        val token = trimmed.takeWhile { it == '`' || it == '~' }
        return token.takeIf { it.length >= 3 }
    }

    private fun findClosingFence(
        text: String,
        starts: List<Int>,
        fromLine: Int,
        lastLine: Int,
        fence: String,
    ): Int? {
        for (line in fromLine..lastLine) {
            if (lineContent(text, starts, line).trim().startsWith(fence)) return line
        }
        return null
    }
}
