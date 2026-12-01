package dev.quarkdown.editor.document

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests du parser `.editorconfig` maison (plan 6 §5) : sections et globs,
 * clés lues, alias `tab_width`, commentaires, entrée corrompue, puis
 * application au texte sauvegardé (trim trailing / ligne finale).
 */
class EditorConfigTest : QuarkdownTest() {
    @Test
    fun `section globale s applique a tous les fichiers`() {
        val prefs = EditorConfig.parse("[*]\nindent_size = 2\n", "note.qd")

        assertEquals(2, prefs.indentSize)
    }

    @Test
    fun `glob d extension matche le bon suffixe`() {
        val qd = EditorConfig.parse("[*.qd]\nindent_size = 8\n", "note.qd")
        val md = EditorConfig.parse("[*.qd]\nindent_size = 8\n", "note.md")
        val markdown = EditorConfig.parse("[*.markdown]\nindent_size = 6\n", "note.markdown")
        val other = EditorConfig.parse("[*.md]\nindent_size = 6\n", "note.markdown")

        assertEquals(8, qd.indentSize)
        assertEquals(4, md.indentSize)
        assertEquals(6, markdown.indentSize)
        assertEquals(4, other.indentSize)
    }

    @Test
    fun `indent_style tab bascule useSpaces a faux`() {
        val tab = EditorConfig.parse("[*]\nindent_style = tab\n", "a.qd")
        val space = EditorConfig.parse("[*]\nindent_style = space\n", "a.qd")

        assertFalse(tab.useSpaces)
        assertTrue(space.useSpaces)
    }

    @Test
    fun `indent_size lit et borne par la positivite`() {
        assertEquals(2, EditorConfig.parse("[*]\nindent_size = 2\n", "a.qd").indentSize)
        assertEquals(4, EditorConfig.parse("[*]\nindent_size = 0\n", "a.qd").indentSize)
        assertEquals(4, EditorConfig.parse("[*]\nindent_size = abc\n", "a.qd").indentSize)
    }

    @Test
    fun `tab_width sert d alias quand indent_size est absent`() {
        val alias = EditorConfig.parse("[*]\ntab_width = 3\n", "a.qd")
        val overridden = EditorConfig.parse("[*]\ntab_width = 3\nindent_size = 5\n", "a.qd")
        val sizeTab =
            EditorConfig.parse("[*]\ntab_width = 3\nindent_size = tab\n", "a.qd")

        assertEquals(3, alias.indentSize)
        assertEquals(5, overridden.indentSize)
        assertEquals(3, sizeTab.indentSize)
    }

    @Test
    fun `booleens de sauvegarde lus dans les deux sens`() {
        val on = EditorConfig.parse("[*]\ntrim_trailing_whitespace = true\ninsert_final_newline = 1\n", "a.qd")
        val off = EditorConfig.parse("[*]\ntrim_trailing_whitespace = false\ninsert_final_newline = 0\n", "a.qd")
        val junk = EditorConfig.parse("[*]\ntrim_trailing_whitespace = bidule\n", "a.qd")

        assertTrue(on.trimTrailing)
        assertTrue(on.finalNewline)
        assertFalse(off.trimTrailing)
        assertFalse(off.finalNewline)
        assertFalse(junk.trimTrailing)
    }

    @Test
    fun `commentaires et clés inconnues ignorées`() {
        val prefs =
            EditorConfig.parse(
                "# commentaire\n; autre commentaire\n[*]\ncharset = utf-8\nunknown_key = 42\nindent_size = 2\n",
                "a.qd",
            )

        assertEquals(2, prefs.indentSize)
        assertEquals(EditorConfigPrefs(indentSize = 2), prefs)
    }

    @Test
    fun `entrée corrompue retombe sur les défauts sans exception`() {
        val corrupt =
            listOf(
                "n'importe quoi sans structure",
                "[section non fermée",
                "[*]\n= valeur sans clé\nindent_size =",
                "[][][]\n***",
                "[*]\nindent_size = -4\nindent_style = rien",
            )

        for (raw in corrupt) {
            assertEquals("entrée : $raw", EditorConfigPrefs(), EditorConfig.parse(raw, "a.qd"))
        }
    }

    @Test
    fun `dernière section correspondante gagne`() {
        val prefs =
            EditorConfig.parse(
                "[*]\nindent_size = 2\n[*.qd]\nindent_size = 8\n[*.txt]\nindent_size = 6\n",
                "note.qd",
            )

        assertEquals(8, prefs.indentSize)
    }

    @Test
    fun `clés avant la première section s'appliquent aussi`() {
        val prefs = EditorConfig.parse("indent_size = 3\n[*]\ntrim_trailing_whitespace = true\n", "a.md")

        assertEquals(3, prefs.indentSize)
        assertTrue(prefs.trimTrailing)
    }

    // ── applyEditorConfig (application au point unique saveCurrent) ─────────

    @Test
    fun `applyEditorConfig - défauts inchangés`() {
        val content = "ligne avec espaces   \n"

        assertEquals(content, content.applyEditorConfig(EditorConfigPrefs()))
    }

    @Test
    fun `applyEditorConfig - trim des fins de ligne`() {
        val prefs = EditorConfigPrefs(trimTrailing = true)

        assertEquals("a\nb", "a  \nb  ".applyEditorConfig(prefs))
        assertEquals("a\nb\n", "a  \nb  \n".applyEditorConfig(prefs))
        assertEquals("", "   ".applyEditorConfig(prefs))
    }

    @Test
    fun `applyEditorConfig - ligne finale ajoutée une fois seulement`() {
        val prefs = EditorConfigPrefs(finalNewline = true)

        assertEquals("texte\n", "texte".applyEditorConfig(prefs))
        assertEquals("texte\n", "texte\n".applyEditorConfig(prefs))
        assertEquals("", "".applyEditorConfig(prefs))
    }

    @Test
    fun `applyEditorConfig - trim et ligne finale combinés`() {
        val prefs = EditorConfigPrefs(trimTrailing = true, finalNewline = true)

        assertEquals("a\nb\n", "a \nb  ".applyEditorConfig(prefs))
    }

    @Test
    fun `applyEditorConfig - préserve les fins de ligne CRLF`() {
        val prefs = EditorConfigPrefs(trimTrailing = true, finalNewline = true)

        assertEquals("a\r\nb\r\n", "a  \r\nb  \r\n".applyEditorConfig(prefs))
        // Ligne finale ajoutée avec le même séparateur que le document.
        assertEquals("a\r\nb\r\n", "a\r\nb".applyEditorConfig(prefs))
    }
}
