package com.quarkdown.shared.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Puce ordonnée : `1.` ou `1)` — le numéro est incrémenté à la continuation. */
private val ORDERED_MARKER = Regex("""^(\d+)([.)])(\s+)""")

/** Puce non ordonnée : `-`, `*` ou `+`. */
private val UNORDERED_MARKER = Regex("""^([-*+])(\s+)""")

/** Tâche : case `[ ]`/`[x]`/`[X]` juste après un marqueur de puce. */
private val TASK_MARKER = Regex("""^(?:\d+[.)]|[-*+])\s+\[[ xX]\]\s+""")

/** Blockquote : `>` suivi d'un espace optionnel. */
private val BLOCKQUOTE_MARKER = Regex("""^>(\s?)""")

/** Marqueur vide (liste/quote/tâche abandonnée à la Entrée). */
private val EMPTY_MARKER = Regex("""^(\d+[.)]|[-*+]|>)(\s+\[[ xX]\])?\s*$""")

/**
 * Retourne la chaîne à insérer à [cursorPos] quand l'utilisateur presse
 * Entrée : toujours `"\n"` suivi de l'indentation de la ligne courante,
 * éventuellement prolongée par la continuation Quarkdown.
 *
 * Continuations :
 * - `- `/`* `/`+ ` → nouvelle puce de même type ;
 * - `- [ ] `/`- [x] ` → nouvelle case vide (`- [ ] `) ;
 * - `1. `/`2) ` → puce ordonnée incrémentée (`2. `, `3) `), case de tâche
 *   conservée si présente (`1. [ ] ` → `2. [ ] `) ;
 * - `> ` → blockquote continué ;
 * - marqueur vide (ex. `- ` ou `- [ ]` sans contenu) → aucune continuation
 *   (la liste s'arrête) ;
 * - ligne vide → simple retour à la ligne, indentation seule.
 */
fun computeNewLine(
    text: String,
    cursorPos: Int,
): String {
    val pos = cursorPos.coerceIn(0, text.length)
    val lineStart = text.lastIndexOf('\n', pos - 1) + 1
    val lineBefore = text.substring(lineStart, pos)
    return "\n" + lineBefore.indentation() + lineBefore.listContinuation()
}

/**
 * Détecte l'insertion d'un unique `"\n"` par [current] et applique
 * [computeNewLine] : retourne la valeur corrigée (texte + curseur), ou null
 * si l'édition n'est pas une simple touche Entrée (rien à ajuster).
 */
fun applyAutoIndent(
    previous: TextFieldValue,
    current: TextFieldValue,
): TextFieldValue? {
    if (current.text.length != previous.text.length + 1) return null
    val cursor = current.selection.end
    if (cursor <= 0 || cursor > current.text.length) return null
    if (current.text[cursor - 1] != '\n') return null
    val pos = cursor - 1
    if (current.text.removeRange(pos, cursor) != previous.text) return null

    val insertion = computeNewLine(previous.text, pos)
    if (insertion == "\n") return null
    val newText = previous.text.substring(0, pos) + insertion + previous.text.substring(pos)
    return TextFieldValue(text = newText, selection = TextRange(pos + insertion.length))
}

/** Indentation (espaces/tabs) en tête de ligne. */
private fun String.indentation(): String = takeWhile { it == ' ' || it == '\t' }

/** Contenu de la ligne après son indentation. */
private fun String.contentAfterIndent(): String = substring(indentation().length)

/**
 * Continuation de puce/blockquote pour le contenu [this] d'une ligne.
 * Retourne "" s'il n'y a rien à continuer (ligne vide ou marqueur seul).
 */
private fun String.listContinuation(): String {
    val content = contentAfterIndent()
    if (content.isBlank()) return ""
    if (EMPTY_MARKER.matches(content)) return ""

    // Tâche (`- [ ] x`, `1. [x] x`) : la case est réinitialisée à vide.
    val task = if (TASK_MARKER.find(content) != null) "[ ] " else ""

    ORDERED_MARKER.find(content)?.let { match ->
        val number = match.groupValues[1].toLongOrNull() ?: return ""
        return "${number + 1}${match.groupValues[2]}${match.groupValues[3]}$task"
    }
    UNORDERED_MARKER.find(content)?.let { match ->
        return "${match.groupValues[1]}${match.groupValues[2]}$task"
    }
    BLOCKQUOTE_MARKER.find(content)?.let { match ->
        val space = match.groupValues[1].ifEmpty { " " }
        return ">$space"
    }
    return ""
}
