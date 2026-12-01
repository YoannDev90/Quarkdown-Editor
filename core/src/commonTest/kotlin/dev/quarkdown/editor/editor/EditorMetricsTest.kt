package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests des métriques d'éditeur et de la navigation par ligne. */
class EditorMetricsTest : QuarkdownTest() {
    @Test
    fun `lineStartOffset - lignes successives`() {
        val text = "abc\ndef\nghi"
        assertEquals(0, lineStartOffset(text, 1))
        assertEquals(4, lineStartOffset(text, 2))
        assertEquals(8, lineStartOffset(text, 3))
    }

    @Test
    fun `lineStartOffset - ligne finale vide après saut de ligne`() {
        assertEquals(4, lineStartOffset("abc\n", 2))
    }

    @Test
    fun `lineStartOffset - hors document`() {
        assertNull(lineStartOffset("abc", 0))
        assertNull(lineStartOffset("abc", 2))
    }

    @Test
    fun `lineCount - texte vide compte une ligne`() {
        assertEquals(1, lineCount(""))
        assertEquals(3, lineCount("a\nb\nc"))
        assertEquals(4, lineCount("a\nb\nc\n"))
    }

    @Test
    fun `countWords - espaces et sauts de ligne`() {
        assertEquals(0, countWords(""))
        assertEquals(0, countWords("   \n\t "))
        assertEquals(3, countWords("un deux\ntrois"))
    }

    @Test
    fun `countWords - ponctuation collée au mot`() {
        assertEquals(2, countWords("Bonjour, monde!"))
    }
}
