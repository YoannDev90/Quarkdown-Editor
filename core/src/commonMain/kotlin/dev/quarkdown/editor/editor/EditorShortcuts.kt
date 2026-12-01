package dev.quarkdown.editor.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Action de raccourci clavier déduite d'une touche + modificateurs. */
enum class ShortcutAction { UNDO, REDO, SAVE, FIND, REPLACE, PALETTE }

/**
 * Logique pure des raccourcis, testable sans Compose runtime : Ctrl/Cmd+Z
 * annule, Ctrl+Y ou Ctrl+Shift+Z rétablit, Ctrl+S sauvegarde, Ctrl+F cherche et
 * Ctrl+H ouvre le remplacement, Ctrl+K ou Ctrl+Shift+P la palette de
 * commandes. Null si la combinaison ne correspond à aucun raccourci (ou touche
 * seule sans modificateur).
 */
fun shortcutActionFor(
    key: Key,
    ctrl: Boolean,
    meta: Boolean,
    shift: Boolean,
): ShortcutAction? {
    if (!ctrl && !meta) return null
    return when (key) {
        Key.Z -> if (shift) ShortcutAction.REDO else ShortcutAction.UNDO
        Key.Y -> ShortcutAction.REDO
        Key.S -> ShortcutAction.SAVE
        Key.F -> ShortcutAction.FIND
        Key.H -> ShortcutAction.REPLACE
        Key.K -> ShortcutAction.PALETTE
        Key.P -> if (shift) ShortcutAction.PALETTE else null
        else -> null
    }
}

/**
 * Raccourcis clavier matériels de l'éditeur (undo/redo, sauvegarde, recherche,
 * remplacement).
 *
 * Best-effort : certaines IME Android interceptent Ctrl+Z avant Compose, et
 * Ctrl+S/Ctrl+F peuvent être consommés par le système sur certains appareils.
 */
fun Modifier.editorShortcuts(
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit = {},
    onFind: () -> Unit = {},
    onReplace: () -> Unit = {},
    onPalette: () -> Unit = {},
): Modifier =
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
            ShortcutAction.SAVE -> {
                onSave()
                true
            }
            ShortcutAction.FIND -> {
                onFind()
                true
            }
            ShortcutAction.REPLACE -> {
                onReplace()
                true
            }
            ShortcutAction.PALETTE -> {
                onPalette()
                true
            }
            null -> false
        }
    }

/** Bornes de l'indentation Tab : `.editorconfig` mal rempli ne doit pas rester. */
const val MIN_TAB_INDENT = 1

/** Voir [MIN_TAB_INDENT]. */
const val MAX_TAB_INDENT = 16

/**
 * Indique si [key] doit insérer une indentation (plan 8 §3).
 *
 * Tab sans Ctrl/Cmd **ni Shift** : Shift+Tab est volontairement laissé à la
 * traversée de focus. L'outdent n'est pas au plan, et une fois Tab consommé
 * pour ce champ, Shift+Tab reste la seule échappatoire clavier (a11y).
 */
fun isTabIndentKey(
    key: Key,
    ctrl: Boolean,
    meta: Boolean,
    shift: Boolean,
): Boolean = key == Key.Tab && !ctrl && !meta && !shift

/**
 * Insertion pure de l'indentation Tab à la position du curseur : `indentSize`
 * espaces si `useSpaces`, sinon un `\t`. Si une sélection est active elle est
 * remplacée par le curseur post-insertion (insertion simple, pas d'indentation
 * de bloc). L'auto-indent existant reste inchangé : il ne s'applique qu'aux
 * retours à la ligne.
 */
fun applyTabIndent(
    value: TextFieldValue,
    useSpaces: Boolean,
    indentSize: Int,
): TextFieldValue {
    val size = indentSize.coerceIn(MIN_TAB_INDENT, MAX_TAB_INDENT)
    val indent = if (useSpaces) " ".repeat(size) else "\t"
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    return TextFieldValue(
        text = value.text.substring(0, cursor) + indent + value.text.substring(cursor),
        selection = TextRange(cursor + indent.length),
    )
}

/**
 * Touche Tab de l'éditeur (plan 8 §3) : insère comme un éditeur de code.
 *
 * Choix assumé : Tab est **consommé** pour ce champ, ce qui empêche la
 * traversée de focus par Tab — la traversée reste possible ailleurs (tous les
 * autres champs) et en arrière via Shift+Tab. Régression a11y signalée dans le
 * rapport plan 8.
 */
fun Modifier.editorTabShortcut(onTab: () -> Unit): Modifier =
    onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        if (!isTabIndentKey(event.key, event.isCtrlPressed, event.isMetaPressed, event.isShiftPressed)) {
            return@onKeyEvent false
        }
        onTab()
        true
    }
