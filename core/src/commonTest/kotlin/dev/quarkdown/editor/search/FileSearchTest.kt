package dev.quarkdown.editor.search

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSearchTest : QuarkdownTest() {
    @Test
    fun `finds every occurrence with line and column`() {
        val hits = FileSearch.find("doc", "notes/a.qd", "doc et doc\nautre Doc\ndoc")
        assertEquals(listOf(1 to 1, 1 to 8, 2 to 7, 3 to 1), hits.map { it.line to it.column })
        assertTrue(hits.all { it.path == "notes/a.qd" })
    }

    @Test
    fun `case sensitive mode skips different casings`() {
        val hits = FileSearch.find("Doc", "a.qd", "Doc doc DOC", caseSensitive = true)
        assertEquals(1, hits.size)
        assertEquals(1, hits.first().column)
    }

    @Test
    fun `blank and oversized queries are handled`() {
        assertTrue(FileSearch.find("", "a.qd", "text").isEmpty())
        assertTrue(FileSearch.find("text", "a.qd", "text", maxHits = 0).isEmpty())
        assertTrue(FileSearch.find("absent", "a.qd", "text").isEmpty())
    }

    @Test
    fun `max hits caps the result`() {
        val hits = FileSearch.find("a", "a.qd", "a\na\na\na\n", maxHits = 2)
        assertEquals(2, hits.size)
    }

    @Test
    fun `long lines are clipped around the match`() {
        val line = "x".repeat(200) + "needle" + "y".repeat(200)
        val hit = FileSearch.find("needle", "a.qd", line).single()
        assertTrue(hit.snippet.length <= FileSearch.MAX_SNIPPET_LENGTH + 2)
        assertTrue(hit.snippet.startsWith("…"))
        assertTrue(hit.snippet.endsWith("…"))
        assertTrue(hit.snippet.contains("needle"))
        assertEquals(201, hit.column)
    }

    @Test
    fun `crlf content keeps correct line numbers`() {
        val hits = FileSearch.find("b", "a.qd", "a\r\nb\r\n")
        assertEquals(2, hits.single().line)
        assertEquals("b", hits.single().snippet)
    }
}
