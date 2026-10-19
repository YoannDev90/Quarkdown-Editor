package com.quarkdown.android.ui.editor.diff

/**
 * Une ligne du diff buffer ↔ sauvegarde, côté par côté.
 *
 * Trois familles : [Keep] (présente des deux côtés), [Add] (ajoutée dans le
 * buffer), [Remove] (presente dans la sauvegarde, retirée du buffer).
 */
sealed interface DiffLine {
    val text: String

    /** Ligne identique dans la sauvegarde et dans le buffer. */
    data class Keep(
        override val text: String,
    ) : DiffLine

    /** Ligne absente de la sauvegarde (ajout dans le buffer). */
    data class Add(
        override val text: String,
    ) : DiffLine

    /** Ligne de la sauvegarde absente du buffer (suppression). */
    data class Remove(
        override val text: String,
    ) : DiffLine
}

/**
 * Garde par ligne (plan 8 §2) : au-delà, le document est déclaré trop grand —
 * message plutôt qu'un calcul qui gèlerait l'UI.
 */
const val MAX_DIFF_LINES = 20_000

/**
 * Garde sur le **produit** des longueurs restantes : la table LCS est un
 * `IntArray` de `(n+1)*(m+1)` entiers, donc 2 M cellules ≈ 8 Mo max.
 *
 * Plus fin que [MAX_DIFF_LINES] : deux documents de 20 000 lignes strictement
 * identiques passent (bords communs recouvrés, aucun calcul LCS), tandis que
 * deux documents de 2 000 lignes entièrement hachés tombent dedans. Le recouvrement
 * des bords communs est ce qui rend le garde-product inutile dans le cas nominal
 * (une sauvegarde diffère du buffer sur une seule zone).
 */
const val MAX_DIFF_CELLS = 2_000_000

/**
 * Diff LCS **pur, maison, zéro dépendance** entre la sauvegarde [old] et le
 * buffer [new], ligne par ligne.
 *
 * Algorithme : recouvrement des bords communs (préfixe/suffixe identiques),
 * puis LCS en programmation dynamique sur le « milieu » seulement, avec
 * reprise par remontée. Les bords recouvrés sont rendus en [DiffLine.Keep]
 * sans entrer dans la table.
 *
 * Retourne `null` si le document est **trop grand** : plus de [MAX_DIFF_LINES]
 * lignes d'un côté, ou plus de [MAX_DIFF_CELLS] cellules de DP après
 * recouvrement — c'est au call site d'afficher le message (« trop grand »),
 * jamais de subir un freeze.
 *
 * En cas d'égalité au tie-break de la remontée, la suppression est émise avant
 * l'ajout (ordre naturel d'un diff « - puis + »).
 *
 * Complexité : temps O(n·m) sur les seules lignes non recouvrées, mémoire
 * O(n·m) bornée par [MAX_DIFF_CELLS].
 */
fun diffLines(
    old: List<String>,
    new: List<String>,
): List<DiffLine>? {
    if (old.size > MAX_DIFF_LINES || new.size > MAX_DIFF_LINES) return null

    var prefix = 0
    val maxPrefix = minOf(old.size, new.size)
    while (prefix < maxPrefix && old[prefix] == new[prefix]) prefix++

    var suffix = 0
    val maxSuffix = minOf(old.size - prefix, new.size - prefix)
    while (suffix < maxSuffix && old[old.size - 1 - suffix] == new[new.size - 1 - suffix]) suffix++

    val oldMiddle = old.subList(prefix, old.size - suffix)
    val newMiddle = new.subList(prefix, new.size - suffix)
    if (oldMiddle.size.toLong() * newMiddle.size > MAX_DIFF_CELLS) return null

    val result = ArrayList<DiffLine>(prefix + suffix + oldMiddle.size + newMiddle.size)
    repeat(prefix) { result.add(DiffLine.Keep(old[it])) }
    result.addAll(lcsDiff(oldMiddle, newMiddle))
    for (index in 0 until suffix) {
        result.add(DiffLine.Keep(old[old.size - suffix + index]))
    }
    return result
}

/** LCS en DP sur des milieux déjà débarrassés des bords communs. */
private fun lcsDiff(
    old: List<String>,
    new: List<String>,
): List<DiffLine> {
    val n = old.size
    val m = new.size
    if (n == 0) return new.map { DiffLine.Add(it) }
    if (m == 0) return old.map { DiffLine.Remove(it) }

    val width = m + 1
    val table = IntArray((n + 1) * width)
    for (i in n - 1 downTo 0) {
        val row = i * width
        val nextRow = (i + 1) * width
        val oldLine = old[i]
        for (j in m - 1 downTo 0) {
            table[row + j] =
                if (oldLine == new[j]) {
                    table[nextRow + j + 1] + 1
                } else {
                    maxOf(table[nextRow + j], table[row + j + 1])
                }
        }
    }

    val result = ArrayList<DiffLine>(n + m)
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            old[i] == new[j] -> {
                result.add(DiffLine.Keep(old[i]))
                i++
                j++
            }
            table[(i + 1) * width + j] >= table[i * width + j + 1] -> {
                result.add(DiffLine.Remove(old[i]))
                i++
            }
            else -> {
                result.add(DiffLine.Add(new[j]))
                j++
            }
        }
    }
    while (i < n) {
        result.add(DiffLine.Remove(old[i]))
        i++
    }
    while (j < m) {
        result.add(DiffLine.Add(new[j]))
        j++
    }
    return result
}
