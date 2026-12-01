package dev.quarkdown.editor.editor

/** Titre ATX du document source (`# Titre`). */
data class DocumentHeading(
    /** Ligne du titre, à partir de 1. */
    val line: Int,
    /** Niveau 1..6. */
    val level: Int,
    val title: String,
)

/**
 * Titres ATX du document, dans l'ordre, en ignorant les blocs de code
 * délimités par ``` ou ~~~ (un `#` dans un bloc n'est pas un titre).
 */
fun parseHeadings(text: String): List<DocumentHeading> {
    val headings = ArrayList<DocumentHeading>()
    var inFence = false
    var fenceChar = ' '
    var fenceLength = 0
    var lineNumber = 0
    for (raw in text.lineSequence()) {
        lineNumber++
        val line = raw.trimStart()
        val fence = line.takeWhile { it == '`' || it == '~' }
        if (fence.length >= 3) {
            if (!inFence) {
                inFence = true
                fenceChar = fence[0]
                fenceLength = fence.length
            } else if (fence[0] == fenceChar && fence.length >= fenceLength) {
                inFence = false
            }
            continue
        }
        if (inFence) continue
        val hashes = line.takeWhile { it == '#' }.length
        if (hashes in 1..6 && line.length > hashes && line[hashes] == ' ') {
            headings += DocumentHeading(lineNumber, hashes, line.substring(hashes).trim())
        }
    }
    return headings
}

/**
 * Index (0-based) du dernier titre situé au plus tard à [offset], ou -1 si le
 * curseur est avant le premier titre.
 */
fun headingSectionAt(
    text: String,
    offset: Int,
): Int {
    val line = lineAt(text, offset)
    var section = -1
    for ((index, heading) in parseHeadings(text).withIndex()) {
        if (heading.line > line) break
        section = index
    }
    return section
}

/** Ligne du titre d'index [index], ou null hors bornes. */
fun headingLineAt(
    text: String,
    index: Int,
): Int? = parseHeadings(text).getOrNull(index)?.line

private fun lineAt(
    text: String,
    offset: Int,
): Int {
    val end = offset.coerceIn(0, text.length)
    var line = 1
    for (i in 0 until end) {
        if (text[i] == '\n') line++
    }
    return line
}
