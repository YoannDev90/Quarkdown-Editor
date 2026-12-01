package dev.quarkdown.editor.editor

/** Déclencheurs déclarés par Quarkdown (`.`, `:`, `{`) + `[` du sous-plan. */
private val TRIGGER_CHARS = charArrayOf('.', ':', '{', '[')

/**
 * Une complétion se déclenche quand on vient d'insérer un caractère déclencheur.
 * Retourne le caractère inséré, ou null si l'édition n'est pas un déclencheur.
 */
fun insertedTrigger(
    previous: String?,
    current: String,
): Char? {
    if (previous == null || current.length != previous.length + 1) return null
    if (!current.startsWith(previous)) return null
    val inserted = current[previous.length]
    return inserted.takeIf { it in TRIGGER_CHARS }
}

/** Caractère inséré et offset (UTF-16) de l'insertion. */
data class SingleInsertion(
    val offset: Int,
    val character: Char,
)

/**
 * Détecte l'insertion d'un **seul** caractère entre [previous] et [current],
 * où qu'elle soit dans le texte (contrairement à [insertedTrigger], limité à
 * l'append). Sert notamment à déclencher le formatage à la frappe sur Entrée.
 */
fun singleInsertion(
    previous: String,
    current: String,
): SingleInsertion? {
    if (current.length != previous.length + 1) return null
    var index = 0
    while (index < previous.length && previous[index] == current[index]) index++
    if (!current.regionMatches(index + 1, previous, index, previous.length - index)) return null
    return SingleInsertion(index, current[index])
}
