package dev.quarkdown.editor.editor

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPaletteTest : QuarkdownTest() {
    private val commands =
        listOf(
            PaletteCommand("new_tab", "Nouvel onglet", "fichier créer"),
            PaletteCommand("save", "Enregistrer", "sauvegarder fichier"),
            PaletteCommand("preview", "Aperçu", "preview rendu"),
            PaletteCommand("settings", "Réglages", "préférences"),
        )

    @Test
    fun `empty query keeps insertion order`() {
        assertEquals(commands, filterCommands(commands, "  "))
    }

    @Test
    fun `finds by label prefix and keyword`() {
        assertEquals(listOf("save"), filterCommands(commands, "enreg").map { it.id })
        assertEquals(listOf("save"), filterCommands(commands, "sauvegarde").map { it.id })
        assertEquals(setOf("new_tab", "save"), filterCommands(commands, "fich").map { it.id }.toSet())
    }

    @Test
    fun `supports fuzzy subsequences`() {
        assertEquals("preview", filterCommands(commands, "aper").first().id)
        assertEquals("settings", filterCommands(commands, "rgl").first().id)
    }

    @Test
    fun `no match returns an empty list`() {
        assertTrue(filterCommands(commands, "zzzz").isEmpty())
    }

    @Test
    fun `score rewards word boundaries`() {
        val boundary = fuzzyScore("new tab", "nt")!!
        val inside = fuzzyScore("plant", "nt")!!
        assertTrue(boundary > inside)
        assertNull(fuzzyScore("abc", "ba"))
    }
}
