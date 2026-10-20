package dev.quarkdown.editor.document

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * Tests de la détection de références à un fichier (`.read {…}`, liens
 * markdown) sous le curseur.
 */
class DocumentReferenceTest : QuarkdownTest() {
    @Test
    fun `fileReferenceAt - lecture de fichier`() {
        val text = ".read {demo.txt}"
        assertEquals("demo.txt", DocumentReference.fileReferenceAt(text, 3))
        assertEquals("demo.txt", DocumentReference.fileReferenceAt(text, 8))
        assertEquals("demo.txt", DocumentReference.fileReferenceAt(text, text.length - 1))
    }

    @Test
    fun `fileReferenceAt - include, csv et bibliography`() {
        assertEquals("a.qd", DocumentReference.fileReferenceAt(".include {a.qd}", 5))
        assertEquals("b.csv", DocumentReference.fileReferenceAt(".csv {b.csv}", 4))
        assertEquals("c.bib", DocumentReference.fileReferenceAt(".bibliography {c.bib}", 8))
    }

    @Test
    fun `fileReferenceAt - accolades collees`() {
        assertEquals("demo.txt", DocumentReference.fileReferenceAt(".read{demo.txt}", 5))
    }

    @Test
    fun `fileReferenceAt - lien markdown local`() {
        val text = "voir [le fichier](docs/notes.qd)"
        assertEquals("docs/notes.qd", DocumentReference.fileReferenceAt(text, 20))
    }

    @Test
    fun `fileReferenceAt - ancre et url ignorees`() {
        assertNull(DocumentReference.fileReferenceAt("voir [l'ancre](#intro)", 15))
        assertNull(DocumentReference.fileReferenceAt("voir [le site](https://quarkdown.com)", 20))
    }

    @Test
    fun `fileReferenceAt - hors reference`() {
        assertNull(DocumentReference.fileReferenceAt("texte simple", 3))
        // Le curseur est sur le point qui introduit l'appel : hors référence.
        assertNull(DocumentReference.fileReferenceAt(".read {demo.txt}", 0))
        // Après l'accolade fermante : hors référence.
        assertNull(DocumentReference.fileReferenceAt(".read {demo.txt}", 16))
    }

    @Test
    fun `fileReferenceAt - argument vide ignore`() {
        assertNull(DocumentReference.fileReferenceAt(".read {}", 5))
    }

    @Test
    fun `resolve - fichier present`() {
        val base = createTempDirectory()
        val file = File(base, "demo.txt").apply { writeText("x") }
        assertEquals(file.canonicalPath, DocumentReference.resolve(base, "demo.txt")?.canonicalPath)
    }

    @Test
    fun `resolve - sous-dossier`() {
        val base = createTempDirectory()
        val dir = File(base, "docs").apply { mkdirs() }
        val file = File(dir, "notes.qd").apply { writeText("x") }
        assertEquals(file.canonicalPath, DocumentReference.resolve(base, "docs/notes.qd")?.canonicalPath)
    }

    @Test
    fun `resolve - fichier absent`() {
        val base = createTempDirectory()
        assertNull(DocumentReference.resolve(base, "absent.txt"))
    }

    @Test
    fun `resolve - traversal refuse`() {
        val base = createTempDirectory()
        val outside = File(base.parentFile, "evade.txt").apply { writeText("x") }
        assertNull(DocumentReference.resolve(base, "../${outside.name}"))
    }

    @Test
    fun `resolve - chemin vide refuse`() {
        val base = createTempDirectory()
        assertNull(DocumentReference.resolve(base, " "))
    }

    private fun createTempDirectory(): File = createTempDirectory(prefix = "qd-ref-").toFile().apply { deleteOnExit() }
}
