package com.quarkdown.android.ui.editor

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests unitaires du mini-renderer markdown du hover
 * ([buildHoverMarkdown]) : gras, italique, code, titres, listes, liens.
 */
class LspHoverMarkdownTest {

    private val colors = lightColorScheme()

    @Test
    fun `gras - doubles asterisques en gras`() {
        val result = buildHoverMarkdown("**gras**", colors)
        assertEquals("gras", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `italique - asterisque simple en italique`() {
        val result = buildHoverMarkdown("*tilde*", colors)
        assertEquals("tilde", result.text)
        assertTrue(
            result.spanStyles.any {
                it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic
            },
        )
    }

    @Test
    fun `code inline - accents graves en style monospace`() {
        val result = buildHoverMarkdown("appeler `compose()` ici", colors)
        assertEquals("appeler compose() ici", result.text)
        assertTrue(
            result.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace },
        )
    }

    @Test
    fun `titre - hashachs retires et texte en gras`() {
        val result = buildHoverMarkdown("## Paramètres", colors)
        assertEquals("Paramètres", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `liste - puce ajoutee devant l'element`() {
        val result = buildHoverMarkdown("- premier élément", colors)
        assertEquals("• premier élément", result.text)
    }

    @Test
    fun `lien - texte conservé et souligne, url ignorée`() {
        val result = buildHoverMarkdown("voir [docs](https://example.com) !", colors)
        assertEquals("voir docs !", result.text)
        assertTrue(result.spanStyles.any { it.item.textDecoration == TextDecoration.Underline })
    }

    @Test
    fun `bloc de code - lignes entre triple accents en monospace`() {
        val result = buildHoverMarkdown("```\nval x = 1\n```", colors)
        assertTrue(result.text.contains("val x = 1"))
        assertTrue(
            result.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace },
        )
    }

    @Test
    fun `texte brut - pas de style ajouté`() {
        val result = buildHoverMarkdown("description simple", colors)
        assertEquals("description simple", result.text)
        assertTrue(result.spanStyles.isEmpty())
    }

    @Test
    fun `plusieurs lignes - retours a la ligne preserves`() {
        val result = buildHoverMarkdown("ligne une\nligne deux", colors)
        assertEquals("ligne une\nligne deux", result.text)
    }
}
