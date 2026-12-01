package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SingleInsertionTest : QuarkdownTest() {
    @Test
    fun `detects a newline in the middle`() {
        val insertion = singleInsertion("abc", "ab\nc")
        assertEquals(2, insertion?.offset)
        assertEquals('\n', insertion?.character)
    }

    @Test
    fun `detects an insertion at the end`() {
        val insertion = singleInsertion("ab", "abX")
        assertEquals(2, insertion?.offset)
        assertEquals('X', insertion?.character)
    }

    @Test
    fun `rejects replacing a selection`() {
        // Remplacer une sélection garde la longueur : ce n'est pas une insertion.
        assertNull(singleInsertion("abcd", "aXcd"))
    }

    @Test
    fun `rejects deletions, pastes and identical text`() {
        assertNull(singleInsertion("abc", "ab"))
        assertNull(singleInsertion("abc", "abXYc"))
        assertNull(singleInsertion("abc", "abc"))
        assertNull(singleInsertion("", ""))
    }
}
