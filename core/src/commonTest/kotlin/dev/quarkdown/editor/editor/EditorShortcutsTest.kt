package dev.quarkdown.editor.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests de la logique pure des raccourcis undo/redo clavier. */
class EditorShortcutsTest : QuarkdownTest() {
    @Test
    fun `ctrl + Z sans shift - annuler`() {
        assertEquals(ShortcutAction.UNDO, shortcutActionFor(Key.Z, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `ctrl + shift + Z - rétablir`() {
        assertEquals(ShortcutAction.REDO, shortcutActionFor(Key.Z, ctrl = true, meta = false, shift = true))
    }

    @Test
    fun `ctrl + Y - rétablir`() {
        assertEquals(ShortcutAction.REDO, shortcutActionFor(Key.Y, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `meta (Cmd) + Z - annuler`() {
        assertEquals(ShortcutAction.UNDO, shortcutActionFor(Key.Z, ctrl = false, meta = true, shift = false))
    }

    @Test
    fun `Z sans modificateur - ignoré`() {
        assertNull(shortcutActionFor(Key.Z, ctrl = false, meta = false, shift = false))
    }

    @Test
    fun `touche inconnue avec ctrl - ignoré`() {
        assertNull(shortcutActionFor(Key.A, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `ctrl + S - sauvegarder`() {
        assertEquals(ShortcutAction.SAVE, shortcutActionFor(Key.S, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `ctrl + F - rechercher`() {
        assertEquals(ShortcutAction.FIND, shortcutActionFor(Key.F, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `ctrl + K et ctrl + shift + P - palette`() {
        assertEquals(ShortcutAction.PALETTE, shortcutActionFor(Key.K, ctrl = true, meta = false, shift = false))
        assertEquals(ShortcutAction.PALETTE, shortcutActionFor(Key.P, ctrl = true, meta = false, shift = true))
        assertNull(shortcutActionFor(Key.P, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `ctrl + H - remplacer`() {
        assertEquals(ShortcutAction.REPLACE, shortcutActionFor(Key.H, ctrl = true, meta = false, shift = false))
    }

    @Test
    fun `meta (Cmd) + S - sauvegarder`() {
        assertEquals(ShortcutAction.SAVE, shortcutActionFor(Key.S, ctrl = false, meta = true, shift = false))
    }

    @Test
    fun `tab sans modificateur - indentation`() {
        assertTrue(isTabIndentKey(Key.Tab, ctrl = false, meta = false, shift = false))
    }

    @Test
    fun `tab avec ctrl ou meta - ignoré`() {
        assertFalse(isTabIndentKey(Key.Tab, ctrl = true, meta = false, shift = false))
        assertFalse(isTabIndentKey(Key.Tab, ctrl = false, meta = true, shift = false))
    }

    @Test
    fun `tab avec shift - laissé à la traversée de focus`() {
        assertFalse(isTabIndentKey(Key.Tab, ctrl = false, meta = false, shift = true))
    }

    @Test
    fun `tab insère des espaces au curseur`() {
        val result = applyTabIndent(TextFieldValue("ab", selection = TextRange(1)), useSpaces = true, indentSize = 4)
        assertEquals("a    b", result.text)
        assertEquals(5, result.selection.end)
    }

    @Test
    fun `tab insère un tabulateur sans useSpaces`() {
        val result = applyTabIndent(TextFieldValue(""), useSpaces = false, indentSize = 4)
        assertEquals("\t", result.text)
        assertEquals(1, result.selection.end)
    }

    @Test
    fun `indentSize hors bornes - borné`() {
        assertEquals(" ", applyTabIndent(TextFieldValue(""), true, 0).text)
        assertEquals(" ".repeat(MAX_TAB_INDENT), applyTabIndent(TextFieldValue(""), true, 999).text)
    }

    @Test
    fun `sélection inversée - insertion à la position du curseur`() {
        // Curseur à l'index 1, ancre à 3 : l'indentation part du curseur.
        val result = applyTabIndent(TextFieldValue("abcd", selection = TextRange(3, 1)), useSpaces = true, indentSize = 2)
        assertEquals("a  bcd", result.text)
        assertEquals(3, result.selection.end)
    }
}
