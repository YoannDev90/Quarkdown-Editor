package com.quarkdown.shared.diff

import com.quarkdown.shared.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests du diff LCS pur (plan 8 §5) : cas nommés, zéro dépendance Compose.
 */
class LineDiffTest : QuarkdownTest() {
    private fun render(lines: List<DiffLine>): List<String> =
        lines.map {
            when (it) {
                is DiffLine.Keep -> "K:${it.text}"
                is DiffLine.Add -> "+:${it.text}"
                is DiffLine.Remove -> "-:${it.text}"
            }
        }

    @Test
    fun `identique - tout keep`() {
        val old = listOf("un", "deux")
        val result = diffLines(old, old)
        assertEquals(listOf("K:un", "K:deux"), render(result!!))
    }

    @Test
    fun `ajout de ligne en fin`() {
        val result = diffLines(listOf("a"), listOf("a", "b"))
        assertEquals(listOf("K:a", "+:b"), render(result!!))
    }

    @Test
    fun `suppression de ligne`() {
        val result = diffLines(listOf("a", "b"), listOf("a"))
        assertEquals(listOf("K:a", "-:b"), render(result!!))
    }

    @Test
    fun `remplacement mixte`() {
        val result =
            diffLines(listOf("a", "b", "c", "d"), listOf("a", "B", "c", "e"))
        assertEquals(listOf("K:a", "-:b", "+:B", "K:c", "-:d", "+:e"), render(result!!))
    }

    @Test
    fun `ancien vide - uniquement des ajouts`() {
        val result = diffLines(emptyList(), listOf("a", "b"))
        assertEquals(listOf("+:a", "+:b"), render(result!!))
    }

    @Test
    fun `nouveau vide - uniquement des suppressions`() {
        val result = diffLines(listOf("a"), emptyList())
        assertEquals(listOf("-:a"), render(result!!))
    }

    @Test
    fun `nouvelle ligne finale`() {
        // "a\nb" vs "a\nb\n" : le split garde la ligne vide de fin.
        val result = diffLines("a\nb".split('\n'), "a\nb\n".split('\n'))
        assertEquals(listOf("K:a", "K:b", "+:"), render(result!!))
    }

    @Test
    fun `une seule ligne remplacee`() {
        val result = diffLines(listOf("x"), listOf("y"))
        assertEquals(listOf("-:x", "+:y"), render(result!!))
    }

    @Test
    fun `lignes dupliquees - plus longue sous-sequence`() {
        // LCS = 2 (« a », « a ») : le « x » central part, le trailing « x » arrive.
        val result = diffLines(listOf("a", "x", "a"), listOf("a", "a", "x"))
        assertEquals(listOf("K:a", "-:x", "K:a", "+:x"), render(result!!))
    }

    @Test
    fun `insertion au milieu - bords communs recouverts`() {
        val old = List(50) { "ligne $it" } + listOf("centre") + List(50) { "fin $it" }
        val new = List(50) { "ligne $it" } + listOf("inseree") + listOf("centre") + List(50) { "fin $it" }
        val result = diffLines(old, new)!!
        assertEquals(1, result.count { it is DiffLine.Add })
        assertEquals(0, result.count { it is DiffLine.Remove })
        assertTrue(result.any { it is DiffLine.Add && it.text == "inseree" })
    }

    @Test
    fun `trop de lignes - trop grand`() {
        val big = List(MAX_DIFF_LINES + 1) { "l$it" }
        assertNull(diffLines(big, big))
    }

    @Test
    fun `produit de dp trop grand - trop grand`() {
        // Bords communs minimaux : le milieu (2 000 × 2 000) dépasse
        // MAX_DIFF_CELLS → pas de table LCS.
        val old = listOf("#") + List(2_000) { "a$it" }
        val new = listOf("#") + List(2_000) { "b$it" }
        assertNull(diffLines(old, new))
    }

    @Test
    fun `gros documents identiques - bords recouverts, pas de trop grand`() {
        val big = List(MAX_DIFF_LINES) { "l$it" }
        val result = diffLines(big, big)
        assertEquals(MAX_DIFF_LINES, result!!.size)
        assertTrue(result.all { it is DiffLine.Keep })
    }
}
