package dev.quarkdown.editor.editor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** État de la recherche/remplacement affiché par `SearchOverlay`. */
data class SearchState(
    val query: String = "",
    val replaceText: String = "",
    val caseSensitive: Boolean = false,
    val useRegex: Boolean = false,
    /** Offsets de début des correspondances dans le texte. */
    val matches: List<Int> = emptyList(),
    /**
     * Longueurs réelles de chaque correspondance (aligné sur [matches]).
     * Variables en mode regex (`a+` → 3 sur "aaa") — contrairement à
     * `query.length`, faux hors littéral.
     */
    val matchLengths: List<Int> = emptyList(),
    /** Index de la correspondance courante dans [matches] ; -1 si aucune. */
    val currentIndex: Int = -1,
)

/**
 * Contrôleur de recherche/remplacement, pur Kotlin (testable sans Compose).
 *
 * La recherche est littérale par défaut, ou regex si [SearchState.useRegex] ;
 * la casse est sensible si [SearchState.caseSensitive]. Les correspondances
 * sont exposées comme offsets de début ; les plages détaillées (nécessaires au
 * remplacement, longueur variable en mode regex) sont conservées en interne.
 */
class SearchController {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    fun setQuery(
        query: String,
        text: String,
    ) {
        _state.value = _state.value.copy(query = query)
        refresh(text, resetIndex = true)
    }

    fun setReplaceText(replaceText: String) {
        _state.value = _state.value.copy(replaceText = replaceText)
    }

    fun setCaseSensitive(
        enabled: Boolean,
        text: String,
    ) {
        _state.value = _state.value.copy(caseSensitive = enabled)
        refresh(text, resetIndex = true)
    }

    fun setUseRegex(
        enabled: Boolean,
        text: String,
    ) {
        _state.value = _state.value.copy(useRegex = enabled)
        refresh(text, resetIndex = true)
    }

    /**
     * Recalcule les correspondances de [query] dans [text] (par défaut celles
     * de l'état courant) et les expose dans [SearchState.matches].
     */
    fun find(
        text: String,
        query: String = _state.value.query,
        caseSensitive: Boolean = _state.value.caseSensitive,
    ): List<Int> {
        _state.value = _state.value.copy(query = query, caseSensitive = caseSensitive)
        return refresh(text, resetIndex = false)
    }

    /** Passe à la correspondance suivante (boucle en fin de liste). */
    fun next() = move(1)

    /** Passe à la correspondance précédente (boucle en début de liste). */
    fun previous() = move(-1)

    /** Offset de début de la correspondance courante, ou null. */
    fun currentOffset(): Int? = _state.value.matches.getOrNull(_state.value.currentIndex)

    /** Longueur de la correspondance courante (0 si aucune). */
    fun currentMatchLength(): Int = _state.value.matchLengths.getOrNull(_state.value.currentIndex) ?: 0

    /**
     * Remplace la correspondance courante de [text] par [replacement] et
     * recalcule les correspondances ; retourne le texte mis à jour (inchangé
     * s'il n'y a aucune correspondance courante).
     */
    fun replaceCurrent(
        text: String,
        replacement: String = _state.value.replaceText,
    ): String {
        val state = _state.value
        val found = matchesFor(text)
        if (found.isEmpty()) return text
        val index = state.currentIndex.coerceIn(0, found.lastIndex)
        val updated = replaceRange(text, found[index], replacement, state)
        refresh(updated, resetIndex = false)
        return updated
    }

    /**
     * Remplace toutes les correspondances de [text] par [replacement] ;
     * retourne le texte mis à jour. En mode regex, [replacement] peut
     * référencer des groupes (`$1`, `$2`, …).
     */
    fun replaceAll(
        text: String,
        replacement: String = _state.value.replaceText,
    ): String {
        val state = _state.value
        val found = matchesFor(text)
        if (found.isEmpty()) return text
        val updated =
            if (state.useRegex) {
                buildRegex(state)?.replace(text, replacement) ?: return text
            } else {
                replaceAllLiteral(text, found, replacement)
            }
        refresh(updated, resetIndex = true)
        return updated
    }

    /** Ferme la recherche : efface la requête et les correspondances. */
    fun clear() {
        _state.value = SearchState()
    }

    private fun move(delta: Int) {
        val state = _state.value
        val size = state.matches.size
        if (size == 0) return
        _state.value = state.copy(currentIndex = (state.currentIndex + delta + size) % size)
    }

    private fun refresh(
        text: String,
        resetIndex: Boolean,
    ): List<Int> {
        val state = _state.value
        val found = matchesFor(text)
        val matches = found.map { it.first }
        val lengths = found.map { it.last - it.first + 1 }
        val index =
            when {
                matches.isEmpty() -> -1
                resetIndex -> 0
                else -> state.currentIndex.coerceIn(0, matches.lastIndex)
            }
        _state.value = state.copy(matches = matches, matchLengths = lengths, currentIndex = index)
        return matches
    }

    /** Correspondances (plages) de la requête courante dans [text]. */
    private fun matchesFor(text: String): List<IntRange> {
        val regex = buildRegex(_state.value) ?: return emptyList()
        return regex.findAll(text).map { it.range }.toList()
    }

    /** Regex de recherche ; null si la requête est vide ou invalide. */
    private fun buildRegex(state: SearchState): Regex? {
        val query = state.query
        if (query.isEmpty()) return null
        val pattern = if (state.useRegex) query else Regex.escape(query)
        val options =
            if (state.caseSensitive) {
                emptySet()
            } else {
                setOf(RegexOption.IGNORE_CASE)
            }
        return runCatching { Regex(pattern, options) }.getOrNull()
    }

    private fun replaceRange(
        text: String,
        range: IntRange,
        replacement: String,
        state: SearchState,
    ): String {
        if (!state.useRegex) {
            return text.substring(0, range.first) + replacement + text.substring(range.last + 1)
        }
        // En mode regex, la première occurrence à partir du début du match est
        // ce match : `replaceFirst` y applique le remplacement (avec `$1`, …).
        val regex = buildRegex(state) ?: return text
        val tail = text.substring(range.first)
        return text.substring(0, range.first) + regex.replaceFirst(tail, replacement)
    }

    private fun replaceAllLiteral(
        text: String,
        ranges: List<IntRange>,
        replacement: String,
    ): String {
        val builder = StringBuilder(text.length)
        var cursor = 0
        for (range in ranges) {
            builder.append(text, cursor, range.first).append(replacement)
            cursor = range.last + 1
        }
        builder.append(text, cursor, text.length)
        return builder.toString()
    }
}
