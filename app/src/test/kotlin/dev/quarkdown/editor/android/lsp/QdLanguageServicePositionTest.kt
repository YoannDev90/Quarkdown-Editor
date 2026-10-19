package dev.quarkdown.editor.android.lsp

import dev.quarkdown.editor.android.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests unitaires des conversions offset UTF-16 <-> position LSP.
 * Les offsets Compose/Java sont déjà du UTF-16 : aucune conversion byte.
 */
class QdLanguageServicePositionTest : QuarkdownTest() {
    // --- positionAt ---

    @Test
    fun `positionAt - offset 0 sur texte vide`() {
        val position = QdLanguageService.positionAt("", 0)
        assertEquals(0, position.line)
        assertEquals(0, position.character)
    }

    @Test
    fun `positionAt - offset négatif est borné à 0`() {
        val position = QdLanguageService.positionAt("hello", -5)
        assertEquals(0, position.line)
        assertEquals(0, position.character)
    }

    @Test
    fun `positionAt - offset au-delà de la longueur est borné`() {
        val text = "ab"
        val position = QdLanguageService.positionAt(text, 100)
        assertEquals(0, position.line)
        assertEquals(2, position.character)
    }

    @Test
    fun `positionAt - premier caractère`() {
        val position = QdLanguageService.positionAt("hello", 0)
        assertEquals(0, position.line)
        assertEquals(0, position.character)
    }

    @Test
    fun `positionAt - au milieu de la première ligne`() {
        val position = QdLanguageService.positionAt("hello world", 6)
        assertEquals(0, position.line)
        assertEquals(6, position.character)
    }

    @Test
    fun `positionAt - juste après un retour à la ligne`() {
        val text = "line1\nline2"
        val position = QdLanguageService.positionAt(text, 6)
        assertEquals(1, position.line)
        assertEquals(0, position.character)
    }

    @Test
    fun `positionAt - fin de ligne`() {
        val text = "abc\ndef"
        val position = QdLanguageService.positionAt(text, 3)
        assertEquals(0, position.line)
        assertEquals(3, position.character)
    }

    @Test
    fun `positionAt - ligne suivante`() {
        val text = "abc\ndef"
        val position = QdLanguageService.positionAt(text, 5)
        assertEquals(1, position.line)
        assertEquals(1, position.character)
    }

    @Test
    fun `positionAt - lignes multiples`() {
        val text = "a\nbb\nccc\ndddd"
        // offsets : a=0 \n=1 b=2 b=3 \n=4 c=5 c=6 c=7 \n=8 d=9...
        assertEquals(3, QdLanguageService.positionAt(text, 10).line)
        assertEquals(1, QdLanguageService.positionAt(text, 10).character)
        assertEquals(2, QdLanguageService.positionAt(text, 6).line)
        assertEquals(1, QdLanguageService.positionAt(text, 6).character)
    }

    @Test
    fun `positionAt - offset à la fin du texte`() {
        val text = "abc\ndef"
        val position = QdLanguageService.positionAt(text, text.length)
        assertEquals(1, position.line)
        assertEquals(3, position.character)
    }

    @Test
    fun `positionAt - ligne vide entre deux lignes`() {
        val text = "a\n\nb"
        // a=0 \n=1 \n=2 b=3
        assertEquals(1, QdLanguageService.positionAt(text, 2).line)
        assertEquals(0, QdLanguageService.positionAt(text, 2).character)
        assertEquals(2, QdLanguageService.positionAt(text, 3).line)
        assertEquals(0, QdLanguageService.positionAt(text, 3).character)
    }

    @Test
    fun `positionAt - caractères accentués et emoji`() {
        val text = "éà🚀\nxyz"
        // é=0 à=1 🚀=2..3 (surrogate pair) \n=4
        val position = QdLanguageService.positionAt(text, 5)
        assertEquals(1, position.line)
        assertEquals(0, position.character)
    }

    // --- offsetAt ---

    @Test
    fun `offsetAt - origine`() {
        assertEquals(0, QdLanguageService.offsetAt("hello", 0, 0))
    }

    @Test
    fun `offsetAt - ligne négative bornée à 0`() {
        assertEquals(0, QdLanguageService.offsetAt("a\nb", -1, 0))
    }

    @Test
    fun `offsetAt - caractère négatif borné à la ligne`() {
        val text = "abc"
        assertEquals(0, QdLanguageService.offsetAt(text, 0, -5))
    }

    @Test
    fun `offsetAt - ligne au-delà du texte`() {
        val text = "abc"
        assertEquals(text.length, QdLanguageService.offsetAt(text, 10, 0))
    }

    @Test
    fun `offsetAt - première ligne`() {
        val text = "hello world"
        assertEquals(6, QdLanguageService.offsetAt(text, 0, 6))
    }

    @Test
    fun `offsetAt - deuxième ligne`() {
        val text = "abc\ndef"
        assertEquals(5, QdLanguageService.offsetAt(text, 1, 1))
    }

    @Test
    fun `offsetAt - caractère au-delà de la ligne borné au bout`() {
        val text = "abc\ndef"
        // ligne 0 ne fait que 3 caractères
        assertEquals(3, QdLanguageService.offsetAt(text, 0, 100))
    }

    @Test
    fun `offsetAt - ligne vide`() {
        val text = "a\n\nb"
        // ligne 1 est vide : lineStart=2, lineEnd=2
        assertEquals(2, QdLanguageService.offsetAt(text, 1, 5))
    }

    // --- allers-retours offset -> position -> offset ---

    @Test
    fun `roundtrip - chaque offset d'un texte multiline`() {
        val text = "hello\nworld\n\nfoo bar"
        for (offset in 0..text.length) {
            val position = QdLanguageService.positionAt(text, offset)
            val back = QdLanguageService.offsetAt(text, position.line, position.character)
            assertEquals("offset $offset", offset, back)
        }
    }

    @Test
    fun `roundtrip - texte vide`() {
        val position = QdLanguageService.positionAt("", 0)
        assertEquals(0, QdLanguageService.offsetAt("", position.line, position.character))
    }

    @Test
    fun `roundtrip - accents et emojis`() {
        val text = "éà🚀ünïcode\net une ligne deux"
        for (offset in 0..text.length) {
            val position = QdLanguageService.positionAt(text, offset)
            val back = QdLanguageService.offsetAt(text, position.line, position.character)
            assertEquals("offset $offset", offset, back)
        }
    }

    @Test
    fun `roundtrip - offset sur un saut de ligne`() {
        val text = "abc\ndef"
        // offset 3 = '\n' de la ligne 0
        val position = QdLanguageService.positionAt(text, 3)
        assertEquals(0, position.line)
        assertEquals(3, position.character)
        assertEquals(3, QdLanguageService.offsetAt(text, position.line, position.character))
    }
}
