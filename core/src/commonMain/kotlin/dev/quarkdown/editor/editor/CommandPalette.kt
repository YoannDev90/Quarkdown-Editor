package dev.quarkdown.editor.editor

/** Action proposée par la palette de commandes. */
data class PaletteCommand(
    val id: String,
    val label: String,
    /** Synonymes pour la recherche (« nouveau », « fichier »…). */
    val keywords: String = "",
)

/**
 * Filtre [commands] par [query] (recherche floue par sous-séquence sur le
 * libellé et les mots-clés). Une requête vide renvoie les [limit] premières
 * commandes dans l'ordre d'origine.
 */
fun filterCommands(
    commands: List<PaletteCommand>,
    query: String,
    limit: Int = 8,
): List<PaletteCommand> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return commands.take(limit)
    return commands
        .mapNotNull { command ->
            val score =
                fuzzyScore(command.label.lowercase(), needle)
                    ?: fuzzyScore(command.keywords.lowercase(), needle)
                    ?: return@mapNotNull null
            command to score
        }.sortedWith(compareByDescending<Pair<PaletteCommand, Int>> { it.second }.thenBy { it.first.label })
        .take(limit)
        .map { it.first }
}

/**
 * Score d'une correspondance par sous-séquence (plus haut = meilleur), null si
 * [needle] n'est pas une sous-séquence de [haystack]. Bonus pour les débuts de
 * mot et les caractères consécutifs.
 */
internal fun fuzzyScore(
    haystack: String,
    needle: String,
): Int? {
    if (needle.isEmpty()) return 0
    var score = 0
    var index = 0
    var previous = -2
    for (char in needle) {
        var found = -1
        var i = index
        while (i < haystack.length) {
            if (haystack[i] == char) {
                found = i
                break
            }
            i++
        }
        if (found < 0) return null
        val boundary = found == 0 || !haystack[found - 1].isLetterOrDigit()
        score += 2
        if (boundary) score += 3
        if (found == previous + 1) score += 1
        previous = found
        index = found + 1
    }
    return score
}
