package dev.quarkdown.editor.files

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests de la navigation pure de l'arbre SAF (plan 6 §7) : entrée,
 * remontée, fil d'Ariane, filtrage/tri du listing, détection binaire.
 * Aucune dépendance Android : logique testée sans Robolectric.
 */
class TreeStateTest : QuarkdownTest() {
    private fun entry(
        name: String,
        isDirectory: Boolean = false,
        type: String? = null,
        uri: String = "content://tree/document/$name",
    ) = TreeEntry(uri = uri, name = name, isDirectory = isDirectory, type = type)

    private fun rootState() =
        TreeState(
            rootUri = "content://tree",
            currentUri = "content://tree",
            crumbs = listOf(TreeCrumb("content://tree", "Racine")),
            entries = emptyList(),
            loading = false,
        )

    // ── entrée / remontée / fil d'Ariane ────────────────────────────────────

    @Test
    fun `enter - descend dans un repertoire et vide le listing`() {
        val child = entry("Docs", isDirectory = true, uri = "content://tree/document/Docs")
        val next = rootState().enter(child)!!

        assertEquals("content://tree/document/Docs", next.currentUri)
        assertEquals(listOf(TreeCrumb("content://tree", "Racine"), TreeCrumb(child.uri, "Docs")), next.crumbs)
        assertTrue(next.entries.isEmpty())
        assertTrue(next.loading)
    }

    @Test
    fun `enter - un fichier ou soi-meme ne change rien`() {
        val state = rootState()

        assertNull(state.enter(entry("note.qd")))
        assertNull(state.enter(entry("Racine", isDirectory = true, uri = "content://tree")))
    }

    @Test
    fun `up - remonte d'un niveau et est bloqué a la racine`() {
        val root = rootState()
        assertNull(root.up())

        val child = entry("Docs", isDirectory = true, uri = "content://tree/document/Docs")
        val deep = root.enter(child)!!
        val inner = deep.enter(entry("deep", isDirectory = true, uri = "content://tree/document/Docs/deep"))!!

        val back = inner.up()!!
        assertEquals("content://tree/document/Docs", back.currentUri)
        assertEquals(2, back.crumbs.size)
        assertTrue(back.entries.isEmpty())
        assertTrue(back.loading)

        assertEquals(root.crumbs, back.up()!!.crumbs)
    }

    @Test
    fun `crumbTo - saut direct sans passer par chaque niveau`() {
        val a = entry("a", isDirectory = true, uri = "content://tree/document/a")
        val b = entry("b", isDirectory = true, uri = "content://tree/document/b")
        val state = rootState().enter(a)!!.enter(b)!!

        val jump = state.crumbTo(0)!!
        assertEquals("content://tree", jump.currentUri)
        assertEquals(1, jump.crumbs.size)
        assertTrue(jump.loading)

        assertNull(state.crumbTo(state.crumbs.lastIndex))
        assertNull(state.crumbTo(-1))
        assertNull(state.crumbTo(state.crumbs.size))
    }

    // ── listing ─────────────────────────────────────────────────────────────

    @Test
    fun `withEntries - filtre les binaires trie repertoire puis alpha`() {
        val result =
            rootState()
                .withEntries(
                    listOf(
                        entry("Docs", isDirectory = true),
                        entry("b.qd"),
                        entry("photo.png", type = "image/png"),
                        entry("Zeta.md"),
                        entry("archive.zip"),
                        entry("archive", isDirectory = true),
                    ),
                )

        assertFalse(result.loading)
        assertEquals(
            listOf("archive", "Docs", "b.qd", "Zeta.md"),
            result.entries.map { it.name },
        )
    }

    @Test
    fun `isTextualFile - mime textuel ouvert sans se fier a l extension`() {
        assertTrue(entry("data.blob", type = "text/markdown").isTextualFile())
        assertTrue(entry("inconnu", type = "application/octet-stream").isTextualFile())
        assertFalse(entry("inconnu.png", type = "image/png").isTextualFile())
        assertFalse(entry("doc.pdf", type = "application/pdf").isTextualFile())
        assertFalse(entry("son.mp3", type = "audio/mpeg").isTextualFile())
        assertTrue(entry("dossier", isDirectory = true, type = null).isTextualFile())
    }

    @Test
    fun `isTextualFile - fournisseur muet tranche par extension`() {
        assertTrue(entry("note.qd").isTextualFile())
        assertTrue(entry("NOTE.MD").isTextualFile())
        assertTrue(entry("sans-extension").isTextualFile())
        assertTrue(entry("vide.txt", type = "").isTextualFile())
        assertFalse(entry("archive.tar").isTextualFile())
        assertFalse(entry("logo.JPEG").isTextualFile())
    }
}
