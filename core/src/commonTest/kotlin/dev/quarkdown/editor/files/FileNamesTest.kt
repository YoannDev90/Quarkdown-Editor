package dev.quarkdown.editor.files

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest : QuarkdownTest() {
    @Test
    fun `normal name is valid`() {
        assertTrue(FileNames.isValid("notes.qd"))
        assertTrue(FileNames.isValid("Mes documents"))
    }

    @Test
    fun `blank name is invalid`() {
        assertFalse(FileNames.isValid(""))
        assertFalse(FileNames.isValid("   "))
    }

    @Test
    fun `separators are rejected`() {
        assertFalse(FileNames.isValid("a/b.qd"))
        assertFalse(FileNames.isValid("a\\b.qd"))
        assertFalse(FileNames.isValid("a\u0000b.qd"))
    }

    @Test
    fun `dot entries are rejected`() {
        assertFalse(FileNames.isValid("."))
        assertFalse(FileNames.isValid(".."))
    }

    @Test
    fun `too long name is rejected`() {
        assertFalse(FileNames.isValid("a".repeat(FileNames.MAX_LENGTH + 1)))
        assertTrue(FileNames.isValid("a".repeat(FileNames.MAX_LENGTH)))
    }

    @Test
    fun `normalize trims surrounding spaces`() {
        assertEquals("notes.qd", FileNames.normalize("  notes.qd  "))
    }
}
