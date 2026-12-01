package dev.quarkdown.editor.search

/** Occurrence d'une requête dans un fichier, prête à afficher. */
data class SearchHit(
    /** Chemin relatif à la racine de l'arbre, séparateurs `/`. */
    val path: String,
    /** Ligne, à partir de 1. */
    val line: Int,
    /** Colonne dans la ligne d'origine, à partir de 1. */
    val column: Int,
    /** Extrait de la ligne, centré sur l'occurrence. */
    val snippet: String,
)

/**
 * Recherche littérale multi-fichiers : une ligne peut contenir plusieurs
 * occurrences, la casse est optionnelle, et l'affichage est borné par
 * [maxHits] pour ne pas saturer l'UI sur un gros arbre.
 */
object FileSearch {
    /** Longueur maximale d'un extrait affiché. */
    const val MAX_SNIPPET_LENGTH = 120

    /** Occurrences de [query] dans [content], limitées à [maxHits]. */
    fun find(
        query: String,
        path: String,
        content: String,
        caseSensitive: Boolean = false,
        maxHits: Int = 50,
    ): List<SearchHit> {
        if (query.isEmpty() || maxHits <= 0) return emptyList()
        val hits = ArrayList<SearchHit>()
        var lineNumber = 0
        for (rawLine in content.lineSequence()) {
            lineNumber++
            val line = rawLine.removeSuffix("\r")
            var from = 0
            while (from <= line.length - query.length) {
                val index = line.indexOf(query, from, ignoreCase = !caseSensitive)
                if (index < 0) break
                hits += SearchHit(path, lineNumber, index + 1, snippetOf(line, index, query.length))
                if (hits.size >= maxHits) return hits
                from = index + query.length.coerceAtLeast(1)
            }
        }
        return hits
    }

    /** Fenêtre de [MAX_SNIPPET_LENGTH] caractères centrée sur l'occurrence. */
    private fun snippetOf(
        line: String,
        index: Int,
        length: Int,
    ): String {
        if (line.length <= MAX_SNIPPET_LENGTH) return line.trim()
        val half = ((MAX_SNIPPET_LENGTH - length) / 2).coerceAtLeast(0)
        var start = (index - half).coerceAtLeast(0)
        var end = (start + MAX_SNIPPET_LENGTH).coerceAtMost(line.length)
        start = (end - MAX_SNIPPET_LENGTH).coerceAtLeast(0)
        val window = line.substring(start, end).trim()
        return buildString {
            if (start > 0) append('…')
            append(window)
            if (end < line.length) append('…')
        }
    }
}
