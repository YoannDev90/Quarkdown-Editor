package com.quarkdown.android.ui.editor.core

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests de la logique pure des raccourcis undo/redo clavier. */
class EditorShortcutsTest {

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
}
