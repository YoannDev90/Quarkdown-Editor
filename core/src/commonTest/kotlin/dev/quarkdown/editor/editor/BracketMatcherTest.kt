package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BracketMatcherTest : QuarkdownTest() {
    @Test
    fun `cursor on opening bracket finds closing one`() {
        assertEquals(3 to 9, BracketMatcher.pairAt("foo(a b c)", 3))
    }

    @Test
    fun `cursor just after closing bracket finds opening one`() {
        assertEquals(3 to 9, BracketMatcher.pairAt("foo(a b c)", 10))
    }

    @Test
    fun `nested brackets match their own level`() {
        val text = "{ a [ b ] c }"
        assertEquals(0 to 12, BracketMatcher.pairAt(text, 0))
        assertEquals(4 to 8, BracketMatcher.pairAt(text, 4))
    }

    @Test
    fun `unmatched bracket returns null`() {
        assertNull(BracketMatcher.pairAt("foo(a", 3))
        assertNull(BracketMatcher.pairAt("{ [", 0))
    }

    @Test
    fun `cursor not on a bracket returns null`() {
        assertNull(BracketMatcher.pairAt("plain text", 3))
    }

    @Test
    fun `empty text is safe`() {
        assertNull(BracketMatcher.pairAt("", 0))
        assertNull(BracketMatcher.pairAt("", -1))
    }
}
