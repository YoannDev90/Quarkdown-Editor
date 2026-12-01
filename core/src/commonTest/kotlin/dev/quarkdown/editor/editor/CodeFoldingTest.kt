package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeFoldingTest : QuarkdownTest() {
    @Test
    fun `heading sections end before the next same-or-higher heading`() {
        val text = "# A\nx\n## B\ny\n# C"
        val regions = CodeFolding.regions(text)
        assertTrue(regions.any { it.startLine == 0 && it.endLine == 3 })
        assertTrue(regions.any { it.startLine == 2 && it.endLine == 3 })
        assertFalse(regions.any { it.startLine == 4 })
    }

    @Test
    fun `fenced code blocks fold their content and closing fence`() {
        val text = "```\ncode\nline\n```\nafter\n"
        val regions = CodeFolding.regions(text)
        assertEquals(listOf(0 to 3), regions.map { it.startLine to it.endLine })
    }

    @Test
    fun `tilde fences are supported`() {
        val text = "~~~\na\n~~~\n"
        assertEquals(listOf(0 to 2), CodeFolding.regions(text).map { it.startLine to it.endLine })
    }

    @Test
    fun `folded text hides the region behind a marker and maps offsets`() {
        val text = "# A\na\nb\n# C\nc"
        val regions = CodeFolding.regions(text)
        val folded = CodeFolding.folded(text, regions, setOf(0), "⋯")
        assertEquals("# A\n⋯\n# C\nc", folded.display)
        assertTrue(folded.hasCollapsed)
        assertEquals(0, folded.originalToTransformed(0))
        assertEquals(4, folded.originalToTransformed(4))
        // Le marqueur pointe la fin du pli : un tap l'ouvre.
        assertEquals(8, folded.transformedToOriginal(4))
        assertEquals(8, folded.transformedToOriginal(5))
        assertEquals(8, folded.transformedToOriginal(6))
        assertEquals(text.length, folded.transformedToOriginal(folded.display.length))
    }

    @Test
    fun `marker at end of document has no trailing newline`() {
        val text = "# A\na\nb"
        val folded = CodeFolding.folded(text, CodeFolding.regions(text), setOf(0), "⋯")
        assertEquals("# A\n⋯", folded.display)
    }

    @Test
    fun `overlapping regions keep the enclosing section only`() {
        val text = "# A\na\n## B\nb\nc"
        val folded = CodeFolding.folded(text, CodeFolding.regions(text), setOf(0, 2), "⋯")
        assertEquals("# A\n⋯", folded.display)
    }

    @Test
    fun `no folded line keeps the text unchanged`() {
        val text = "# A\na\n"
        val folded = CodeFolding.folded(text, CodeFolding.regions(text), emptySet(), "⋯")
        assertEquals(text, folded.display)
        assertFalse(folded.hasCollapsed)
    }

    @Test
    fun `empty text is safe`() {
        assertTrue(CodeFolding.regions("").isEmpty())
        val folded = CodeFolding.folded("", emptyList(), setOf(0), "⋯")
        assertEquals("", folded.display)
        assertFalse(folded.hasCollapsed)
    }
}
