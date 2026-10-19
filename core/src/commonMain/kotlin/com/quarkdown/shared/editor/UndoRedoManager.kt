package com.quarkdown.shared.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Taille par défaut de l'historique (nombre maximal d'entrées différentielles). */
private const val DEFAULT_MAX_ENTRIES = 100

/** Fenêtre par défaut de fusion des frappes consécutives. */
private const val DEFAULT_COALESCE_MS = 600L

/**
 * Historique d'éditions à base de **snapshots différentiels**.
 *
 * [recordState] ne stocke jamais le document entier : il calcule le diff entre
 * le dernier état connu et le nouvel état (prefixe + suffixe communs), et
 * conserve uniquement la portion remplacée. Les frappes/suppressions
 * consécutives voisines (sous [coalesceWindowMs]) sont fusionnées en une
 * seule entrée, pour qu'un undo annule un mot plutôt qu'une lettre.
 *
 * Toutes les écritures de l'éditeur doivent passer par [recordState] (via le
 * canal d'engagement de `EditorScreen`) afin que l'historique reste synchronisé
 * avec l'état réel du champ.
 */
class UndoRedoManager(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val coalesceWindowMs: Long = DEFAULT_COALESCE_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * Différentiel entre deux états successifs : remplacer [removed] par
     * [inserted] dans le texte, à partir de l'offset [start].
     */
    private data class Edit(
        val start: Int,
        val removed: String,
        val inserted: String,
        val beforeSelection: TextRange,
        val afterSelection: TextRange,
        val timestamp: Long,
    )

    private var current: TextFieldValue = TextFieldValue("")

    /** Le premier état enregistré pose le socle de l'historique (aucun undo). */
    private var initialized = false

    private val undoStack = ArrayDeque<Edit>()
    private val redoStack = ArrayDeque<Edit>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    /**
     * Enregistre un nouvel état du champ. Le premier état pose le socle :
     * aucun undo n'est possible jusque-là. Aucune entrée n'est créée non plus
     * si le texte n'a pas changé (seule la sélection peut avoir bougé) ; c'est
     * aussi le cas quand l'état enregistré est déjà celui connu (rejeu après
     * un undo/redo, double appel de sécurité).
     */
    fun recordState(value: TextFieldValue) {
        val previous = current
        if (!initialized) {
            initialized = true
            current = value
            refresh()
            return
        }
        if (value.text == previous.text) {
            current = value
            return
        }

        val timestamp = now()
        var edit = diff(previous, value, timestamp)
        val last = undoStack.lastOrNull()
        if (last != null && canCoalesce(last, edit)) {
            undoStack.removeLast()
            edit = merge(last, edit)
        }
        redoStack.clear()

        undoStack.addLast(edit)
        while (undoStack.size > maxEntries) undoStack.removeFirst()

        current = value
        refresh()
    }

    /** Annule la dernière entrée ; retourne l'état restauré, ou null si rien à annuler. */
    fun undo(): TextFieldValue? {
        val edit = undoStack.removeLastOrNull() ?: return null
        val undone = applyInverse(current, edit)
        redoStack.addLast(edit)
        current = undone
        refresh()
        return undone
    }

    /** Rétablit la dernière entrée annulée ; retourne l'état restauré, ou null. */
    fun redo(): TextFieldValue? {
        val edit = redoStack.removeLastOrNull() ?: return null
        val redone = applyForward(current, edit)
        undoStack.addLast(edit)
        current = redone
        refresh()
        return redone
    }

    /**
     * Réinitialise l'historique autour de [value] (changement de document,
     * chargement SAF, …). L'état courant devient [value] et aucun undo n'est
     * possible jusque-là.
     */
    fun reset(value: TextFieldValue = TextFieldValue("")) {
        undoStack.clear()
        redoStack.clear()
        current = value
        initialized = true
        refresh()
    }

    private fun refresh() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    /** Diff prefixe/suffixe communs entre deux textes. */
    private fun diff(
        before: TextFieldValue,
        after: TextFieldValue,
        timestamp: Long,
    ): Edit {
        val oldText = before.text
        val newText = after.text

        var prefix = 0
        val maxPrefix = minOf(oldText.length, newText.length)
        while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) prefix++

        var suffix = 0
        val maxSuffix = minOf(oldText.length - prefix, newText.length - prefix)
        while (suffix < maxSuffix &&
            oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
        ) {
            suffix++
        }

        return Edit(
            start = prefix,
            removed = oldText.substring(prefix, oldText.length - suffix),
            inserted = newText.substring(prefix, newText.length - suffix),
            beforeSelection = before.selection,
            afterSelection = after.selection,
            timestamp = timestamp,
        )
    }

    /** Deux éditions se fusionnent si ce sont des courses consécutives et adjacentes. */
    private fun canCoalesce(
        last: Edit,
        next: Edit,
    ): Boolean {
        if (next.timestamp - last.timestamp > coalesceWindowMs) return false
        val insertionRun =
            last.removed.isEmpty() &&
                next.removed.isEmpty() &&
                next.start == last.start + last.inserted.length
        val deletionRun =
            last.inserted.isEmpty() &&
                next.inserted.isEmpty() &&
                next.start + next.removed.length == last.start
        return insertionRun || deletionRun
    }

    private fun merge(
        first: Edit,
        second: Edit,
    ): Edit =
        when {
            // Course d'insertion : les lettres tapées se suivent.
            first.removed.isEmpty() && second.removed.isEmpty() ->
                first.copy(
                    inserted = first.inserted + second.inserted,
                    afterSelection = second.afterSelection,
                    timestamp = second.timestamp,
                )
            // Course de suppression : retours arrière consécutifs.
            else ->
                first.copy(
                    start = second.start,
                    removed = second.removed + first.removed,
                    afterSelection = second.afterSelection,
                    timestamp = second.timestamp,
                )
        }

    private fun applyForward(
        state: TextFieldValue,
        edit: Edit,
    ): TextFieldValue {
        val text = state.text
        val from = edit.start.coerceIn(0, text.length)
        val to = (edit.start + edit.removed.length).coerceIn(from, text.length)
        return TextFieldValue(
            text = text.substring(0, from) + edit.inserted + text.substring(to),
            selection = edit.afterSelection,
        )
    }

    private fun applyInverse(
        state: TextFieldValue,
        edit: Edit,
    ): TextFieldValue {
        val text = state.text
        val from = edit.start.coerceIn(0, text.length)
        val to = (edit.start + edit.inserted.length).coerceIn(from, text.length)
        return TextFieldValue(
            text = text.substring(0, from) + edit.removed + text.substring(to),
            selection = edit.beforeSelection,
        )
    }
}
