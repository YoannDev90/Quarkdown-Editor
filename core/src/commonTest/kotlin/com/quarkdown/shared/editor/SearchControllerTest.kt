package com.quarkdown.shared.editor

import com.quarkdown.shared.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tests du contrôleur de recherche/remplacement : casse, regex, navigation. */
class SearchControllerTest : QuarkdownTest() {
    private lateinit var controller: SearchController

    @Before
    fun setUp() {
        controller = SearchController()
    }

    @Test
    fun `find - retourne les offsets littéraux`() {
        val matches = controller.find("hello hello world", "hello")

        assertEquals(listOf(0, 6), matches)
        assertEquals(0, controller.state.value.currentIndex)
    }

    @Test
    fun `find - insensible à la casse par défaut`() {
        val matches = controller.find("Hello HELLO hello", "hello")

        assertEquals(listOf(0, 6, 12), matches)
    }

    @Test
    fun `setCaseSensitive - filtre sur la casse exacte`() {
        controller.setCaseSensitive(true, "Hello HELLO hello")

        val matches = controller.find("Hello HELLO hello", "hello")

        assertEquals(listOf(12), matches)
    }

    @Test
    fun `find - requête vide sans correspondance`() {
        assertTrue(controller.find("hello", "").isEmpty())
        assertEquals(-1, controller.state.value.currentIndex)
    }

    @Test
    fun `setQuery - recalcule et réinitialise l'index`() {
        controller.find("foo bar foo bar foo", "foo")
        controller.next()
        assertEquals(1, controller.state.value.currentIndex)

        controller.setQuery("bar", "foo bar foo bar foo")

        assertEquals(listOf(4, 12), controller.state.value.matches)
        assertEquals(0, controller.state.value.currentIndex)
    }

    @Test
    fun `next et previous - bouclent sur les correspondances`() {
        controller.find("aXaXa", "X")
        assertEquals(0, controller.state.value.currentIndex)

        controller.next()
        assertEquals(1, controller.state.value.currentIndex)

        controller.next()
        assertEquals(0, controller.state.value.currentIndex)

        controller.previous()
        assertEquals(1, controller.state.value.currentIndex)
    }

    @Test
    fun `next et previous - sans correspondance, sans effet`() {
        controller.find("abc", "z")

        controller.next()
        controller.previous()

        assertEquals(-1, controller.state.value.currentIndex)
    }

    @Test
    fun `replaceCurrent - remplace la correspondance courante`() {
        controller.find("foo bar foo", "foo")
        controller.setReplaceText("baz")

        val updated = controller.replaceCurrent("foo bar foo")

        assertEquals("baz bar foo", updated)
        assertEquals(listOf(8), controller.state.value.matches)
    }

    @Test
    fun `replaceCurrent - avance à la correspondance suivante`() {
        controller.setReplaceText("X")
        controller.find("foo bar foo", "foo")
        controller.next()

        val updated = controller.replaceCurrent("foo bar foo")

        assertEquals("foo bar X", updated)
    }

    @Test
    fun `replaceCurrent - sans correspondance, texte inchangé`() {
        val text = "rien à remplacer"

        assertEquals(text, controller.replaceCurrent(text))
    }

    @Test
    fun `replaceAll - remplace toutes les correspondances littérales`() {
        controller.find("aXaX", "X")
        controller.setReplaceText("Y")

        assertEquals("aYaY", controller.replaceAll("aXaX"))
    }

    @Test
    fun `replaceAll - remplacement contenant le motif ne boucle pas`() {
        controller.find("X X", "X")
        controller.setReplaceText("XX")

        // Chaque X est remplacé une seule fois ; l'espace reste.
        assertEquals("XX XX", controller.replaceAll("X X"))
    }

    @Test
    fun `replaceAll - sans correspondance, texte inchangé`() {
        val text = "abc"

        assertEquals(text, controller.replaceAll(text, "zzz"))
    }

    @Test
    fun `mode regex - recherche par motif`() {
        controller.setUseRegex(true, "a1b22c")
        controller.setQuery("\\d+", "a1b22c")

        assertEquals(listOf(1, 3), controller.state.value.matches)
    }

    @Test
    fun `matchLengths - longueurs regex variables`() {
        controller.setUseRegex(true, "aaa b aa")
        controller.setQuery("a+", "aaa b aa")

        assertEquals(listOf(0, 6), controller.state.value.matches)
        // Vraies plages (3 et 2), pas query.length (= 2) pour les deux.
        assertEquals(listOf(3, 2), controller.state.value.matchLengths)
    }

    @Test
    fun `matchLengths - littéral égale longueur de la requête`() {
        controller.find("foo bar foo", "foo")

        assertEquals(listOf(3, 3), controller.state.value.matchLengths)
    }

    @Test
    fun `currentMatchLength - suit matchLengths`() {
        controller.setUseRegex(true, "aaa")
        controller.setQuery("a+", "aaa")

        assertEquals(3, controller.currentMatchLength())
    }

    @Test
    fun `mode regex - remplacement avec groupes`() {
        controller.setUseRegex(true, "a1b22c")
        controller.setQuery("(\\d+)", "a1b22c")
        controller.setReplaceText("[$1]")

        assertEquals("a[1]b[22]c", controller.replaceAll("a1b22c"))
    }

    @Test
    fun `mode regex - motif invalide sans crash`() {
        controller.setUseRegex(true, "a(b")
        controller.setQuery("(", "a(b")

        assertTrue(
            controller.state.value.matches
                .isEmpty(),
        )
        assertEquals(-1, controller.state.value.currentIndex)
    }

    @Test
    fun `mode regex - requête littérale échappée`() {
        // En mode littéral, un point n'est pas une classe de caractères.
        assertEquals(listOf(1, 3), controller.find("a.b.c", "."))
    }

    @Test
    fun `currentOffset et currentMatchLength - correspondance courante`() {
        controller.find("hello world", "wor")

        assertEquals(6, controller.currentOffset())
        assertEquals(3, controller.currentMatchLength())
    }

    @Test
    fun `currentOffset - sans correspondance`() {
        controller.find("abc", "zzz")

        assertNull(controller.currentOffset())
        assertEquals(0, controller.currentMatchLength())
    }

    @Test
    fun `clear - remet tout à zéro`() {
        controller.find("foo foo", "foo")
        controller.setReplaceText("bar")

        controller.clear()

        val state = controller.state.value
        assertEquals("", state.query)
        assertEquals("", state.replaceText)
        assertTrue(state.matches.isEmpty())
        assertEquals(-1, state.currentIndex)
        assertFalse(state.caseSensitive)
    }
}
