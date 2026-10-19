package com.quarkdown.shared.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Paires de fermeture, dont `{` des paramètres Quarkdown `.name{param}`. */
private val CLOSING_BY_OPENING =
    mapOf(
        '(' to ')',
        '[' to ']',
        '{' to '}',
        '"' to '"',
        '`' to '`',
    )

/** Caractère d'ouverture correspondant à [char] (ex. `)` → `(`), ou null. */
fun openingBracketFor(char: Char): Char? =
    CLOSING_BY_OPENING.entries
        .firstOrNull { it.value == char && it.key != char }
        ?.key

/** Caractère de fermeture correspondant à [char] (ex. `(` → `)`), ou null. */
fun closingBracketFor(char: Char): Char? = CLOSING_BY_OPENING[char]

/**
 * Détecte l'insertion d'un caractère ouvrant unique par [current] et insère la
 * paire complète, curseur au milieu : retourne la valeur corrigée, ou null si
 * aucune ajustement n'est nécessaire (caractère non ouvrant, paire déjà
 * présente devant le curseur, caractère échappé par `\`, sélection non vide).
 */
fun applyAutoClose(
    previous: TextFieldValue,
    current: TextFieldValue,
): TextFieldValue? {
    if (current.text.length != previous.text.length + 1) return null
    if (previous.selection.start != previous.selection.end) return null

    val pos = previous.selection.end.coerceIn(0, previous.text.length)
    val typed = current.text[pos]
    val closing = closingBracketFor(typed) ?: return null
    // Vérifie une insertion simple du caractère au curseur (pas un collage…).
    if (current.text.substring(0, pos) != previous.text.substring(0, pos)) return null
    if (current.text.substring(pos + 1) != previous.text.substring(pos)) return null

    // Jamais de double fermeture : la paire est déjà là devant le curseur.
    if (previous.text.getOrNull(pos) == closing) return null
    // Caractère échappé (`\(`, `\"`, …) : on laisse tel quel.
    if (previous.text.getOrNull(pos - 1) == '\\') return null

    val newText = previous.text.substring(0, pos) + typed + closing + previous.text.substring(pos)
    return TextFieldValue(text = newText, selection = TextRange(pos + 1))
}
