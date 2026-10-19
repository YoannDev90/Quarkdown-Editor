package dev.quarkdown.editor.android.lsp

import dev.quarkdown.editor.android.QuarkdownTest
import org.eclipse.lsp4j.SymbolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests unitaires du repli client de navigation intra-document
 * (`DocumentNavigator`) : définitions (ancres + appels de fonction)
 * et symboles (titres + commandes).
 */
class LspDocumentNavigatorTest : QuarkdownTest() {
    private val uri = "file:///document.qd"

    // --- symbols ---

    @Test
    fun `symbols - titres et commandes tries par offset`() {
        val text = "# Titre\n\nIntro .align {center}\n\n## Sous-section {#custom}\n"
        val symbols = DocumentNavigator.symbols(text)

        assertEquals(3, symbols.size)

        assertEquals("Titre", symbols[0].name)
        assertEquals(SymbolKind.Namespace, symbols[0].kind)
        assertEquals(0, symbols[0].selectionRange.start.line)

        assertEquals(".align", symbols[1].name)
        assertEquals(SymbolKind.Function, symbols[1].kind)
        assertEquals(2, symbols[1].selectionRange.start.line)

        assertEquals("Sous-section", symbols[2].name)
        assertEquals(SymbolKind.Namespace, symbols[2].kind)
        assertEquals(4, symbols[2].selectionRange.start.line)
    }

    @Test
    fun `symbols - titre sans contenu ni id est ignore`() {
        val symbols = DocumentNavigator.symbols("#\n\n## {#seul}\n")
        assertTrue(symbols.isEmpty())
    }

    @Test
    fun `symbols - texte vide`() {
        assertTrue(DocumentNavigator.symbols("").isEmpty())
    }

    // --- definitions : ancres ---

    @Test
    fun `definition - ancre vers titre avec id personnalise`() {
        val text = "## Intro {#intro}\n\ntexte [voir](#intro) suite\n"
        val cursor = text.indexOf("(#intro)") + 3 // à l'intérieur de l'id

        val locations = DocumentNavigator.definitions(text, uri, cursor)

        assertEquals(1, locations.size)
        assertEquals(uri, locations[0].uri)
        assertEquals(0, locations[0].range.start.line)
    }

    @Test
    fun `definition - ancre vers titre via slug du contenu`() {
        val text = "## My Section\n\nlien [ici](#my-section) fin\n"
        val cursor = text.indexOf("(#my-section)") + 4

        val locations = DocumentNavigator.definitions(text, uri, cursor)

        assertEquals(1, locations.size)
        assertEquals(0, locations[0].range.start.line)
    }

    @Test
    fun `definition - ancre sans titre correspondant`() {
        val text = "## Intro\n\n[voir](#missing)\n"
        val cursor = text.indexOf("(#missing)") + 3

        assertTrue(DocumentNavigator.definitions(text, uri, cursor).isEmpty())
    }

    // --- definitions : appels de fonction ---

    @Test
    fun `definition - occurrence precedente d un appel`() {
        val text = ".align {center}\n\nAutre .align {left}\n"
        val cursor = text.indexOf(".align", 10) + 3 // 2e appel, dans le nom

        val locations = DocumentNavigator.definitions(text, uri, cursor)

        assertEquals(1, locations.size)
        assertEquals(0, locations[0].range.start.line)
    }

    @Test
    fun `definition - occurrence suivante quand le curseur est sur la premiere`() {
        val text = ".align {center}\n\nAutre .align {left}\n"
        val cursor = text.indexOf(".align") + 3 // 1er appel, dans le nom

        val locations = DocumentNavigator.definitions(text, uri, cursor)

        assertEquals(1, locations.size)
        assertEquals(2, locations[0].range.start.line)
    }

    @Test
    fun `definition - fonctions homonymes distintes`() {
        val text = ".align {center}\n\n.autopagebreak\n"
        val cursor = text.indexOf(".align") + 3

        assertTrue(DocumentNavigator.definitions(text, uri, cursor).isEmpty())
    }

    @Test
    fun `definition - curseur hors de toute cible`() {
        val text = "Texte libre\n\n.align {center}\n"
        val cursor = 2

        assertTrue(DocumentNavigator.definitions(text, uri, cursor).isEmpty())
    }
}
