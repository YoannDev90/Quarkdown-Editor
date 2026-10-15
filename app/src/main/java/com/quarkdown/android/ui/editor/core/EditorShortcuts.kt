package com.quarkdown.android.ui.editor.core

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/** Action de raccourci clavier déduite d'une touche + modificateurs. */
enum class ShortcutAction { UNDO, REDO }

/**
 * Logique pure des raccourcis undo/redo, testable sans Compose runtime :
 * Ctrl/Cmd+Z annule, Ctrl+Y ou Ctrl+Shift+Z rétablit. Null si la combinaison
 * ne correspond à aucun raccourci (ou touche seule sans modificateur).
 */
fun shortcutActionFor(key: Key, ctrl: Boolean, meta: Boolean, shift: Boolean): ShortcutAction? {
    if (!ctrl && !meta) return null
    return when (key) {
        Key.Z -> if (shift) ShortcutAction.REDO else ShortcutAction.UNDO
        Key.Y -> ShortcutAction.REDO
        else -> null
    }
}

/**
 * Raccourcis clavier matériels de l'éditeur :
 * Ctrl/Cmd+Z annuler, Ctrl+Y ou Ctrl+Shift+Z rétablir.
 *
 * Best-effort : certaines IME Android interceptent Ctrl+Z avant Compose.
 */
fun Modifier.editorUndoRedoShortcuts(onUndo: () -> Unit, onRedo: () -> Unit): Modifier =
    onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (shortcutActionFor(event.key, event.isCtrlPressed, event.isMetaPressed, event.isShiftPressed)) {
            ShortcutAction.UNDO -> {
                onUndo()
                true
            }
            ShortcutAction.REDO -> {
                onRedo()
                true
            }
            null -> false
        }
    }
