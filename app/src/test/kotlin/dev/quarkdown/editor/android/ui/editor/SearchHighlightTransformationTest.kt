package dev.quarkdown.editor.android.ui.editor

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import dev.quarkdown.editor.android.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests du surlignage de recherche : les longueurs de match viennent de
 * `SearchState.matchLengths` (vraies plages regex), pas de `query.length`.
 */
class SearchHighlightTransformationTest : QuarkdownTest() {
    private val colors = lightColorScheme()

    @Test
    fun `regex variable length - a+ surligne 3 caracteres pas 2`() {
        // "aaa" : a+ capture 3 caractères, query.length serait 2 (faux).
        val transformation =
            SearchHighlightTransformation(
                matches = listOf(0),
                matchLengths = listOf(3),
                currentIndex = 0,
                colors = colors,
            )

        val result = transformation.filter(AnnotatedString("aaa b"))

        val backgrounds = result.text.spanStyles.filter { it.item.background != Color.Unspecified }
        assertEquals(1, backgrounds.size)
        assertEquals(0, backgrounds[0].start)
        assertEquals(3, backgrounds[0].end)
    }

    @Test
    fun `litteral - longueur egale a la requête`() {
        val transformation =
            SearchHighlightTransformation(
                matches = listOf(0, 6),
                matchLengths = listOf(5, 5),
                currentIndex = 1,
                colors = colors,
            )

        val result = transformation.filter(AnnotatedString("hello hello"))

        val backgrounds = result.text.spanStyles.filter { it.item.background != Color.Unspecified }
        assertEquals(2, backgrounds.size)
        assertEquals(0, backgrounds[0].start)
        assertEquals(5, backgrounds[0].end)
        assertEquals(6, backgrounds[1].start)
        assertEquals(11, backgrounds[1].end)
    }

    @Test
    fun `match hors bornes - tronque sans crash`() {
        val transformation =
            SearchHighlightTransformation(
                matches = listOf(2),
                matchLengths = listOf(10),
                currentIndex = 0,
                colors = colors,
            )

        val result = transformation.filter(AnnotatedString("abcd"))

        val backgrounds = result.text.spanStyles.filter { it.item.background != Color.Unspecified }
        assertEquals(1, backgrounds.size)
        assertEquals(2, backgrounds[0].start)
        assertEquals(4, backgrounds[0].end) // tronqué à la fin du texte
    }

    @Test
    fun `matchLengths plus court que matches - ignore sans crash`() {
        val transformation =
            SearchHighlightTransformation(
                matches = listOf(0, 6),
                matchLengths = listOf(5),
                currentIndex = 0,
                colors = colors,
            )

        val result = transformation.filter(AnnotatedString("hello hello"))

        val backgrounds = result.text.spanStyles.filter { it.item.background != Color.Unspecified }
        assertEquals(1, backgrounds.size)
    }

    @Test
    fun `aucune correspondance - texte intact`() {
        val transformation =
            SearchHighlightTransformation(
                matches = emptyList(),
                matchLengths = emptyList(),
                currentIndex = -1,
                colors = colors,
            )

        val result = transformation.filter(AnnotatedString("hello"))

        assertTrue(result.text.spanStyles.isEmpty())
    }
}
