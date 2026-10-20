package dev.quarkdown.editor.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tests de l'auto-indent : copie d'indentation, continuation de puce et de
 * blockquote Quarkdown, arrêt de liste sur marqueur vide.
 */
class AutoIndentTest : QuarkdownTest() {
    @Test
    fun `computeNewLine - copie l'indentation espaces`() {
        assertEquals("\n    ", computeNewLine("    hello", 9))
    }

    @Test
    fun `computeNewLine - copie l'indentation tabs`() {
        assertEquals("\n\t\t", computeNewLine("\t\tfoo", 4))
    }

    @Test
    fun `computeNewLine - ligne vide - simple retour`() {
        assertEquals("\n", computeNewLine("", 0))
    }

    @Test
    fun `computeNewLine - milieu de ligne sans indentation`() {
        assertEquals("\n", computeNewLine("hello world", 5))
    }

    @Test
    fun `computeNewLine - début de ligne indentée`() {
        assertEquals("\n  ", computeNewLine("  hello", 2))
    }

    @Test
    fun `computeNewLine - puce tiret continue`() {
        assertEquals("\n- ", computeNewLine("- item", 6))
    }

    @Test
    fun `computeNewLine - puce astérisque continue`() {
        assertEquals("\n* ", computeNewLine("* item", 6))
    }

    @Test
    fun `computeNewLine - puce plus continue`() {
        assertEquals("\n+ ", computeNewLine("+ item", 6))
    }

    @Test
    fun `computeNewLine - tache non cochée continue`() {
        assertEquals("\n- [ ] ", computeNewLine("- [ ] item", 10))
    }

    @Test
    fun `computeNewLine - tache cochée - case réinitialisée`() {
        assertEquals("\n- [ ] ", computeNewLine("- [x] item", 10))
        assertEquals("\n* [ ] ", computeNewLine("* [X] item", 10))
    }

    @Test
    fun `computeNewLine - tache ordonnée - numéro incrémenté et case conservée`() {
        assertEquals("\n2. [ ] ", computeNewLine("1. [ ] item", 11))
        assertEquals("\n4) [ ] ", computeNewLine("3) [x] item", 11))
    }

    @Test
    fun `computeNewLine - indentation + tache`() {
        assertEquals("\n  - [ ] ", computeNewLine("  - [ ] item", 12))
    }

    @Test
    fun `computeNewLine - puce ordonnée incrémentée`() {
        assertEquals("\n2. ", computeNewLine("1. item", 7))
        assertEquals("\n4) ", computeNewLine("3) item", 7))
    }

    @Test
    fun `computeNewLine - blockquote continue`() {
        assertEquals("\n> ", computeNewLine("> quote", 7))
    }

    @Test
    fun `computeNewLine - citation imbriquee continue`() {
        assertEquals("\n> > ", computeNewLine("> > quote", 9))
        assertEquals("\n> > > ", computeNewLine("> > > quote", 11))
    }

    @Test
    fun `computeNewLine - citation imbriquee avec indentation`() {
        assertEquals("\n  > > ", computeNewLine("  > > quote", 11))
    }

    @Test
    fun `computeNewLine - bloc de code - indentation du bloc`() {
        val text = "```kotlin\nval x = 1"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - bloc de code indente - indentation conservee`() {
        val text = "  ```kotlin\n  val x = 1"
        assertEquals("\n  ", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - bloc de code - pas de continuation de liste`() {
        val text = "```\n- fake list"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - bloc de code - indentation de contenu preservee`() {
        val text = "```\n    deeply indented"
        assertEquals("\n    ", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - fence fermante - le bloc se termine`() {
        val text = "```\ncode\n```"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - fence fermante indentee`() {
        val text = "  ```\n  code\n  ```"
        assertEquals("\n  ", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - hors bloc de code apres fermeture`() {
        val text = "```\ncode\n```\n- item"
        assertEquals("\n- ", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - fence tildes`() {
        val text = "~~~\ncode"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - fence longue refermee par une plus courte`() {
        // ```` n'est pas refermé par ``` : le bloc reste ouvert.
        val text = "````\n```\ncode"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - liste dans un bloc de code referme`() {
        val text = "````\n```\ncode\n````"
        assertEquals("\n", computeNewLine(text, text.length))
    }

    @Test
    fun `computeNewLine - indentation + puce`() {
        assertEquals("\n  - ", computeNewLine("  - item", 8))
    }

    @Test
    fun `computeNewLine - marqueur vide - la liste s'arrête`() {
        assertEquals("\n", computeNewLine("- ", 2))
        assertEquals("\n", computeNewLine("1. ", 3))
        assertEquals("\n", computeNewLine("- [ ]", 5))
        // L'indentation est conservée, seule la puce disparaît.
        assertEquals("\n  ", computeNewLine("  * ", 4))
    }

    @Test
    fun `computeNewLine - bloc non liste - indentation seule`() {
        assertEquals("\n    ", computeNewLine("    # Titre", 11))
    }

    @Test
    fun `applyAutoIndent - ajuste la touche Entrée en fin de puce`() {
        val previous = TextFieldValue("    - item", TextRange(10))
        val current = TextFieldValue("    - item\n", TextRange(11))

        val result = applyAutoIndent(previous, current)

        assertEquals("    - item\n    - ", result?.text)
        assertEquals(result?.text?.length, result?.selection?.end)
    }

    @Test
    fun `applyAutoIndent - ajuste en milieu de ligne`() {
        val previous = TextFieldValue("- motsuite", TextRange(5))
        val current = TextFieldValue("- mot\nsuite", TextRange(6))

        val result = applyAutoIndent(previous, current)

        assertEquals("- mot\n- suite", result?.text)
        assertEquals(8, result?.selection?.end)
    }

    @Test
    fun `applyAutoIndent - simple retour sans ajustement`() {
        val previous = TextFieldValue("abc", TextRange(1))
        val current = TextFieldValue("a\nbc", TextRange(2))

        assertNull(applyAutoIndent(previous, current))
    }

    @Test
    fun `applyAutoIndent - une autre touche n'est pas concernée`() {
        val previous = TextFieldValue("abc", TextRange(3))
        val current = TextFieldValue("abcd", TextRange(4))

        assertNull(applyAutoIndent(previous, current))
    }

    @Test
    fun `applyAutoIndent - insertion multiple n'est pas concernée`() {
        val previous = TextFieldValue("ab", TextRange(2))
        val current = TextFieldValue("ab\n\n", TextRange(4))

        assertNull(applyAutoIndent(previous, current))
    }
}
