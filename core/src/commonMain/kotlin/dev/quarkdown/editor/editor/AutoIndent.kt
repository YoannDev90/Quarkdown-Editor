package dev.quarkdown.editor.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Puce ordonnée : `1.` ou `1)` — le numéro est incrémenté à la continuation. */
private val ORDERED_MARKER = Regex("""^(\d+)([.)])(\s+)""")

/** Puce non ordonnée : `-`, `*` ou `+`. */
private val UNORDERED_MARKER = Regex("""^([-*+])(\s+)""")

/** Tâche : case `[ ]`/`[x]`/`[X]` juste après un marqueur de puce. */
private val TASK_MARKER = Regex("""^(?:\d+[.)]|[-*+])\s+\[[ xX]\]\s+""")

/** Blockquote : un ou plusieurs `>`, chacun suivi d'une espace optionnelle. */
private val BLOCKQUOTE_MARKER = Regex("""^(> ?)+""")

/** Fence de bloc de code : 3+ accents graves ou tildes, chaîne d'information optionnelle. */
private val FENCE_MARKER = Regex("""^(\s*)(`{3,}|~{3,})(.*)$""")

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
 * - `> ` → blockquote continué, citations imbriquées comprises (`> > `) ;
 * - marqueur vide (ex. `- ` ou `- [ ]` sans contenu) → aucune continuation
 *   (la liste s'arrête) ;
 * - ligne vide → simple retour à la ligne, indentation seule.
 *
 * Dans un **bloc de code** (délimité par des fences), aucune continuation n'est
 * appliquée : l'indentation du bloc est conservée, comme dans un éditeur de
 * code.
 */
fun computeNewLine(
    text: String,
    cursorPos: Int,
): String {
    val pos = cursorPos.coerceIn(0, text.length)
    val lineStart = text.lastIndexOf('\n', pos - 1) + 1
    val lineBefore = text.substring(lineStart, pos)

    // Dans un bloc de code : aucune continuation de liste, l'indentation du
    // bloc est conservée (comme dans un éditeur de code). La fence fermante
    // tapée par l'utilisateur ferme le bloc : la ligne suivante reste donc au
    // niveau du bloc, pas plus profond.
    fenceContext(text, pos)?.let { fence ->
        val current = lineBefore.indentation()
        val indent = if (current.length >= fence.indent.length) current else fence.indent
        return "\n$indent"
    }

    return "\n" + lineBefore.indentation() + lineBefore.listContinuation()
}

/**
 * Bloc de code délimité par des fences, ouvert au curseur.
 *
 * @property marker marqueur d'ouverture (`` ``` ``, `~~~`…)
 * @property indent indentation de la ligne d'ouverture
 */
private data class FenceContext(
    val marker: String,
    val indent: String,
)

/**
 * Contexte de fence au curseur, ou null si le curseur n'est pas dans un bloc
 * de code.
 *
 * Les fences sont comptées ligne à ligne depuis le début du document : une
 * fence ouvrante (3+ accents graves ou tildes) ouvre le bloc, une fence
 * fermante (mêmes caractères, au moins aussi longue, sans chaîne
 * d'information) le referme. La ligne courante n'est pas prise en compte :
 * elle n'est pas terminée.
 */
private fun fenceContext(
    text: String,
    cursorPos: Int,
): FenceContext? {
    var open: FenceContext? = null
    val pos = cursorPos.coerceIn(0, text.length)
    var lineStart = 0
    while (lineStart < pos) {
        val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd)
        val match = FENCE_MARKER.find(line)
        if (match != null) {
            val marker = match.groupValues[2]
            val current = open
            if (current == null) {
                open = FenceContext(marker, match.groupValues[1])
            } else if (marker[0] == current.marker[0] &&
                marker.length >= current.marker.length &&
                match.groupValues[3].isBlank()
            ) {
                open = null
            }
        }
        if (lineEnd >= text.length) break
        lineStart = lineEnd + 1
    }
    return open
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
        val prefix = match.value
        // `>` seul → l'espace est ajouté (le markdown l'exige) ; sinon le
        // préfixe est restitué tel quel (citations imbriquées `> > `).
        return if (prefix.endsWith(">")) "> " else prefix
    }
    return ""
}
