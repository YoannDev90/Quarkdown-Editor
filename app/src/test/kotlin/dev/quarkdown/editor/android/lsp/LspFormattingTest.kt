package dev.quarkdown.editor.android.lsp

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LspFormattingTest {
    private fun edit(
        startLine: Int,
        startChar: Int,
        endLine: Int,
        endChar: Int,
        text: String,
    ) = TextEdit(Range(Position(startLine, startChar), Position(endLine, endChar)), text)

    @Test
    fun `inserts indentation and moves the cursor after it`() {
        val text = ".container \\\n"
        val result = applyFormattingEdits(text, text.length, listOf(edit(1, 0, 1, 0, "    ")))
        assertEquals(".container \\\n    ", result?.text)
        assertEquals(17, result?.cursor)
    }

    @Test
    fun `removes a trailing space before the cursor`() {
        val text = "titre \nsuite"
        val result = applyFormattingEdits(text, 7, listOf(edit(0, 5, 0, 6, "")))
        assertEquals("titre\nsuite", result?.text)
        assertEquals(6, result?.cursor)
    }

    @Test
    fun `keeps a cursor before the edit untouched`() {
        val text = "abc \ndef"
        val result = applyFormattingEdits(text, 0, listOf(edit(0, 3, 0, 4, "")))
        assertEquals("abc\ndef", result?.text)
        assertEquals(0, result?.cursor)
    }

    @Test
    fun `returns null when nothing changes`() {
        assertNull(applyFormattingEdits("abc", 1, emptyList()))
        assertNull(applyFormattingEdits("abc", 1, listOf(edit(0, 1, 0, 1, ""))))
    }
}
