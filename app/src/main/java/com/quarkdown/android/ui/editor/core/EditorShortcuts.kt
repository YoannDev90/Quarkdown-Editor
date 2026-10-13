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

/**
 * Raccourcis clavier matériels de l'éditeur :
 * Ctrl/Cmd+Z annuler, Ctrl+Y ou Ctrl+Shift+Z rétablir.
 *
 * Best-effort : certaines IME Android interceptent Ctrl+Z avant Compose.
 */
fun Modifier.editorUndoRedoShortcuts(onUndo: () -> Unit, onRedo: () -> Unit): Modifier =
    onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        if (!event.isCtrlPressed && !event.isMetaPressed) return@onKeyEvent false
        when (event.key) {
            Key.Z -> {
                if (event.isShiftPressed) onRedo() else onUndo()
                true
            }
            Key.Y -> {
                onRedo()
                true
            }
            else -> false
        }
    }
