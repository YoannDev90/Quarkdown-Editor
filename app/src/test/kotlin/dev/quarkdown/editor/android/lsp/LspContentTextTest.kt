package dev.quarkdown.editor.android.lsp

import dev.quarkdown.editor.android.QuarkdownTest
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.MarkedString
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests des helpers d'extraction de texte LSP (hover + complétion). */
class LspContentTextTest : QuarkdownTest() {
    // --- Hover.contentText ---

    @Test
    fun `contentText - null renvoie null`() {
        val hover: Hover? = null
        assertNull(hover.contentText())
    }

    @Test
    fun `contentText - MarkupContent markdown`() {
        val hover = Hover(MarkupContent("markdown", "**gras**"))
        assertEquals("**gras**", hover.contentText())
    }

    @Test
    fun `contentText - MarkupContent vide renvoie null`() {
        val hover = Hover(MarkupContent("markdown", "   "))
        assertNull(hover.contentText())
    }

    @Test
    fun `contentText - Either left avec une chaîne`() {
        val hover =
            Hover().apply {
                contents = Either.forLeft(listOf(Either.forLeft("simple")))
            }
        assertEquals("simple", hover.contentText())
    }

    @Test
    fun `contentText - Either left avec MarkedString`() {
        val hover =
            Hover().apply {
                contents =
                    Either.forLeft(
                        listOf(Either.forRight(MarkedString().apply { value = "doc" })),
                    )
            }
        assertEquals("doc", hover.contentText())
    }

    @Test
    fun `contentText - Either left mélange chaîne et MarkedString`() {
        val hover =
            Hover().apply {
                contents =
                    Either.forLeft(
                        listOf(
                            Either.forLeft("titre"),
                            Either.forRight(MarkedString().apply { value = "détails" }),
                        ),
                    )
            }
        assertEquals("titre\n\ndétails", hover.contentText())
    }

    @Test
    fun `contentText - Either left ignore les entrées vides`() {
        val hover =
            Hover().apply {
                contents =
                    Either.forLeft(
                        listOf(
                            Either.forLeft(""),
                            Either.forRight(MarkedString().apply { value = "   " }),
                            Either.forLeft("utile"),
                        ),
                    )
            }
        assertEquals("utile", hover.contentText())
    }

    @Test
    fun `contentText - Either left vide renvoie null`() {
        val hover =
            Hover().apply {
                contents = Either.forLeft(emptyList())
            }
        assertNull(hover.contentText())
    }

    // --- CompletionItem.documentationText ---

    @Test
    fun `documentationText - null renvoie null`() {
        val item = CompletionItem()
        assertNull(item.documentationText())
    }

    @Test
    fun `documentationText - chaîne`() {
        val item =
            CompletionItem().apply {
                documentation = Either.forLeft("une doc")
            }
        assertEquals("une doc", item.documentationText())
    }

    @Test
    fun `documentationText - MarkupContent`() {
        val item =
            CompletionItem().apply {
                documentation = Either.forRight(MarkupContent("markdown", "**doc**"))
            }
        assertEquals("**doc**", item.documentationText())
    }

    @Test
    fun `documentationText - chaîne vide renvoie null`() {
        val item =
            CompletionItem().apply {
                documentation = Either.forLeft("  ")
            }
        assertNull(item.documentationText())
    }

    @Test
    fun `documentationText - MarkupContent vide renvoie null`() {
        val item =
            CompletionItem().apply {
                documentation = Either.forRight(MarkupContent("markdown", ""))
            }
        assertNull(item.documentationText())
    }
}
