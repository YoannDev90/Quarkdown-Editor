package dev.quarkdown.editor.editor

/**
 * Offset du premier caractère de [line] (1-based), ou `null` si la ligne est
 * hors du document. La ligne 1 commence toujours à 0.
 */
fun lineStartOffset(
    text: String,
    line: Int,
): Int? {
    if (line < 1) return null
    if (line == 1) return 0
    var current = 1
    for (index in text.indices) {
        if (text[index] == '\n') {
            current++
            if (current == line) return index + 1
        }
    }
    return null
}

/** Nombre de lignes, une fin de fichier par `\n` comptant une ligne vide. */
fun lineCount(text: String): Int {
    var count = 1
    for (character in text) {
        if (character == '\n') count++
    }
    return count
}

/**
 * Nombre de mots approximatif (suites de non-espaces). Le Markdown est compté
 * tel quel : la ponctuation reste collée au mot, comme dans la plupart des
 * éditeurs.
 */
fun countWords(text: String): Int {
    var words = 0
    var inWord = false
    for (character in text) {
        if (character.isWhitespace()) {
            inWord = false
        } else if (!inWord) {
            inWord = true
            words++
        }
    }
    return words
}
