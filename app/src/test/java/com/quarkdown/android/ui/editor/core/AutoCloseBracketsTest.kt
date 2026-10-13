package com.quarkdown.android.ui.editor.core

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tests de l'auto-fermeture des paires : `()`, `[]`, `{}` (paramètres
 * Quarkdown `.name{param}`), `""`, `` `` ``, et cas d'exclusion.
 */
@RunWith(RobolectricTestRunner::class)
class AutoCloseBracketsTest {

    private fun value(text: String, cursor: Int = text.length) =
        TextFieldValue(text, TextRange(cursor))

    @Test
    fun `parenthese ouvrante - insère la paire curseur au milieu`() {
        val result = applyAutoClose(value("ab"), value("ab("))

        assertEquals("ab()", result?.text)
        assertEquals(3, result?.selection?.end)
    }

    @Test
    fun `crochet ouvrant - insère la paire`() {
        val result = applyAutoClose(value("ref "), value("ref ["))

        assertEquals("ref []", result?.text)
        assertEquals(5, result?.selection?.end)
    }

    @Test
    fun `accolade ouvrante - insère la paire (paramètres Quarkdown)`() {
        val result = applyAutoClose(value(".name "), value(".name {"))

        assertEquals(".name {}", result?.text)
        assertEquals(7, result?.selection?.end)
    }

    @Test
    fun `guillemet - insère la paire symétrique`() {
        val result = applyAutoClose(value("say "), value("say \""))

        assertEquals("say \"\"", result?.text)
        assertEquals(5, result?.selection?.end)
    }

    @Test
    fun `backtick - insère la paire symétrique`() {
        val result = applyAutoClose(value("code "), value("code `"))

        assertEquals("code ``", result?.text)
        assertEquals(6, result?.selection?.end)
    }

    @Test
    fun `insertion au milieu - le texte suivant reste après la paire`() {
        val result = applyAutoClose(value("ac", cursor = 1), value("a(c", cursor = 2))

        assertEquals("a()c", result?.text)
        assertEquals(2, result?.selection?.end)
    }

    @Test
    fun `paire déjà présente devant le curseur - pas de double fermeture`() {
        val result = applyAutoClose(value(")", cursor = 0), value("(", cursor = 1))

        assertNull(result)
    }

    @Test
    fun `caractère échappé - pas d'auto-fermeture`() {
        val result = applyAutoClose(value("\\", cursor = 1), value("\\(", cursor = 2))

        assertNull(result)
    }

    @Test
    fun `caractère non ouvrant - rien à faire`() {
        assertNull(applyAutoClose(value("ab"), value("abc")))
        assertNull(applyAutoClose(value("a"), value("a)")))
        assertNull(applyAutoClose(value("a"), value("a'")))
    }

    @Test
    fun `sélection non vide - rien à faire`() {
        val previous = value("ab", cursor = 2).let {
            TextFieldValue(it.text, TextRange(0, 2))
        }

        assertNull(applyAutoClose(previous, value("(")))
    }

    @Test
    fun `closingBracketFor - mappings`() {
        assertEquals(')', closingBracketFor('('))
        assertEquals(']', closingBracketFor('['))
        assertEquals('}', closingBracketFor('{'))
        assertEquals('"', closingBracketFor('"'))
        assertEquals('`', closingBracketFor('`'))
        assertNull(closingBracketFor('a'))
        assertNull(closingBracketFor(')'))
    }
}
