package dev.quarkdown.editor.editor

/**
 * Repérage de la paire de parenthèses, crochets ou accolades autour du curseur.
 *
 * Le scan est volontairement simple (il ne tient pas compte des chaînes ni des
 * commentaires) : il sert au surlignage visuel de la paire correspondante.
 */
object BracketMatcher {
    /**
     * Paire encadrant le curseur, sous la forme `(ouverture, fermeture)`.
     *
     * Le caractère sous le curseur est prioritaire, sinon celui qui le précède
     * (curseur juste après une parenthèse fermante ou ouvrante).
     *
     * @return les deux index dans [text], ou null si le curseur n'est pas sur
     *         une paire équilibrée
     */
    fun pairAt(
        text: String,
        cursor: Int,
    ): Pair<Int, Int>? {
        for (index in intArrayOf(cursor, cursor - 1)) {
            if (index !in text.indices) continue
            when (text[index]) {
                '(', '[', '{' -> findMatch(text, index)?.let { return index to it }
                ')', ']', '}' -> findMatch(text, index)?.let { return it to index }
            }
        }
        return null
    }

    private fun findMatch(
        text: String,
        index: Int,
    ): Int? {
        val self = text[index]
        val other =
            when (self) {
                '(' -> ')'
                '[' -> ']'
                '{' -> '}'
                ')' -> '('
                ']' -> '['
                '}' -> '{'
                else -> return null
            }
        val step = if (self in "([{") 1 else -1
        var depth = 0
        var current = index
        while (current in text.indices) {
            when (text[current]) {
                self -> depth++
                other -> {
                    depth--
                    if (depth == 0) return current
                }
            }
            current += step
        }
        return null
    }
}
