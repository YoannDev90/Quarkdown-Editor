package com.quarkdown.android.ui.editor.core

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tests de l'historique d'éditions à snapshots différentiels :
 * undo/redo, coalescence des frappes, plafond, redons invalidés.
 */
@RunWith(RobolectricTestRunner::class)
class UndoRedoManagerTest {

    private var time = 0L

    private fun manager(maxEntries: Int = 100) =
        UndoRedoManager(maxEntries = maxEntries, now = { time })

    private fun value(text: String, cursor: Int = text.length) =
        TextFieldValue(text, TextRange(cursor))

    @Test
    fun `recordState - le premier état ne rend pas l'undo possible`() {
        val manager = manager()

        manager.recordState(value("bonjour"))

        assertFalse(manager.canUndo.value)
        assertNull(manager.undo())
    }

    @Test
    fun `undo - restaure le texte et la sélection précédents`() {
        val manager = manager()
        manager.recordState(value("bonjour", cursor = 7))

        manager.recordState(value("bonjour !", cursor = 9))

        assertTrue(manager.canUndo.value)
        val undone = manager.undo()
        assertEquals("bonjour", undone?.text)
        assertEquals(7, undone?.selection?.end)
        assertTrue(manager.canRedo.value)
    }

    @Test
    fun `redo - rétablit l'état annulé`() {
        val manager = manager()
        manager.recordState(value("a"))
        manager.recordState(value("ab"))

        manager.undo()
        val redone = manager.redo()

        assertEquals("ab", redone?.text)
        assertTrue(manager.canUndo.value)
        assertFalse(manager.canRedo.value)
    }

    @Test
    fun `undo sans entrée - retourne null`() {
        assertNull(manager().undo())
    }

    @Test
    fun `redo sans entrée - retourne null`() {
        assertNull(manager().redo())
    }

    @Test
    fun `coalescence - les frappes rapprochées ne forment qu'une entrée`() {
        val manager = manager()
        manager.recordState(value(""))
        manager.recordState(value("a"))
        time += 100
        manager.recordState(value("ab"))
        time += 100
        manager.recordState(value("abc"))

        val undone = manager.undo()

        assertEquals("", undone?.text)
        assertNull(manager.undo())
    }

    @Test
    fun `coalescence - les frappes éloignées dans le temps restent séparées`() {
        val manager = manager()
        manager.recordState(value(""))
        manager.recordState(value("a"))
        time += 1_000
        manager.recordState(value("ab"))

        assertEquals("a", manager.undo()?.text)
        assertEquals("", manager.undo()?.text)
    }

    @Test
    fun `coalescence - les retours arrière consécutifs ne forment qu'une entrée`() {
        val manager = manager()
        manager.recordState(value("abcd"))
        manager.recordState(value("abc"))
        time += 100
        manager.recordState(value("ab"))

        val undone = manager.undo()

        assertEquals("abcd", undone?.text)
        assertNull(manager.undo())
    }

    @Test
    fun `coalescence - une frappe ailleurs casse la course`() {
        val manager = manager()
        manager.recordState(value("ab"))
        manager.recordState(value("aXb"))
        time += 100
        // Frappe non adjacente à la précédente : nouvelle entrée.
        manager.recordState(value("aXbZ"))

        assertEquals("aXb", manager.undo()?.text)
        assertEquals("ab", manager.undo()?.text)
    }

    @Test
    fun `maxEntries - l'historique est plafonné`() {
        val manager = manager(maxEntries = 3)
        manager.recordState(value(""))
        for (length in 1..5) {
            time += 1_000
            manager.recordState(value("x".repeat(length)))
        }

        // Les trois entrées les plus récentes seulement.
        assertEquals("xxxx", manager.undo()?.text)
        assertEquals("xxx", manager.undo()?.text)
        assertEquals("xx", manager.undo()?.text)
        assertNull(manager.undo())
    }

    @Test
    fun `sélection seule - ne crée aucune entrée`() {
        val manager = manager()
        manager.recordState(value("abc", cursor = 3))

        manager.recordState(value("abc", cursor = 1))

        assertFalse(manager.canUndo.value)
    }

    @Test
    fun `éditer après un undo invalide le redo`() {
        val manager = manager()
        manager.recordState(value("a"))
        manager.recordState(value("ab"))
        manager.undo()
        assertTrue(manager.canRedo.value)

        manager.recordState(value("aZ"))

        assertFalse(manager.canRedo.value)
        assertNull(manager.redo())
    }

    @Test
    fun `reset - vide l'historique autour du nouvel état`() {
        val manager = manager()
        manager.recordState(value("a"))
        manager.recordState(value("ab"))

        manager.reset(value("document neuf"))

        assertFalse(manager.canUndo.value)
        assertFalse(manager.canRedo.value)
        assertNull(manager.undo())
    }

    @Test
    fun `édition au milieu - le diff ne touche que la portion modifiée`() {
        val manager = manager()
        manager.recordState(value("bonjour le monde"))
        time += 1_000

        manager.recordState(value("bonjour BEAU monde"))

        assertEquals("bonjour le monde", manager.undo()?.text)
    }
}
