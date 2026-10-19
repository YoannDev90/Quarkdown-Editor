package com.quarkdown.shared.editor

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
