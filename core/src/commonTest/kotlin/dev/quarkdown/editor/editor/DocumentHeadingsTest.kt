package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentHeadingsTest : QuarkdownTest() {
    private val document =
        """
        # Titre

        texte
        ## Sous-titre

        ```
        # pas un titre
        ```

        ### Profond
        """.trimIndent()

    @Test
    fun `parses atx headings and skips fenced code`() {
        val headings = parseHeadings(document)
        assertEquals(listOf(1 to 1, 2 to 4, 3 to 10), headings.map { it.level to it.line })
        assertEquals(listOf("Titre", "Sous-titre", "Profond"), headings.map { it.title })
    }

    @Test
    fun `section follows the last heading at or before the cursor`() {
        assertEquals(0, headingSectionAt(document, 0))
        assertEquals(-1, headingSectionAt("intro\n# Titre", 0))
        assertEquals(0, headingSectionAt(document, document.indexOf("texte")))
        assertEquals(1, headingSectionAt(document, document.indexOf("pas un titre")))
        assertEquals(2, headingSectionAt(document, document.length))
    }

    @Test
    fun `heading line lookup is bounded`() {
        assertEquals(4, headingLineAt(document, 1))
        assertNull(headingLineAt(document, 3))
        assertNull(headingLineAt(document, -1))
    }

    @Test
    fun `tilde fences and missing space are handled`() {
        val text = "~~~\n# caché\n~~~\n#pas un titre\n# Visible"
        assertEquals(listOf("Visible"), parseHeadings(text).map { it.title })
    }
}
