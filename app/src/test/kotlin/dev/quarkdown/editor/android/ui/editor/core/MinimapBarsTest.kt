package dev.quarkdown.editor.android.ui.editor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Traits de la minimap : lignes vides ignorées, largeur proportionnelle,
 * échantillonnage borné sur les documents longs.
 */
class MinimapBarsTest {
    @Test
    fun `lignes vides ignorees`() {
        val bars = minimapBars(listOf("# Titre", "", "   ", "\t", "texte"))

        assertEquals(listOf(0, 4), bars.map { it.line })
    }

    @Test
    fun `largeur proportionnelle a la longueur`() {
        val short = minimapBars(listOf("a")).single()
        val medium = minimapBars(listOf("x".repeat(40))).single()
        val full = minimapBars(listOf("x".repeat(80))).single()
        val longer = minimapBars(listOf("x".repeat(200))).single()

        assertEquals(0.06f, short.widthFraction, 0.001f)
        assertEquals(0.5f, medium.widthFraction, 0.001f)
        assertEquals(1f, full.widthFraction, 0.001f)
        assertEquals(1f, longer.widthFraction, 0.001f)
    }

    @Test
    fun `echantillonnage borne sur document long`() {
        val lines = (0 until 2_000).map { "ligne $it" }

        val bars = minimapBars(lines, maxBars = 100)

        assertTrue(bars.size <= 101)
        assertTrue(bars.all { it.line % 20 == 0 })
    }

    @Test
    fun `document vide`() {
        assertTrue(minimapBars(emptyList()).isEmpty())
        assertTrue(minimapBars(listOf("", "  ")).isEmpty())
    }
}
