package dev.quarkdown.editor.platform

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileDocumentStoreTest {
    private val directory: File = Files.createTempDirectory("quarkdown-store").toFile()
    private val store = FileDocumentStore()

    @AfterTest
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `ecrit puis lit un document en file`() =
        runTest {
            val file = File(directory, "note.qd")
            val uri = file.toURI().toString()

            store.writeText(uri, "# Salut")

            assertEquals("# Salut", store.readText(uri))
            assertEquals("note.qd", store.displayName(uri))
        }

    @Test
    fun `accepte un chemin nu`() =
        runTest {
            val file = File(directory, "brut.qd")

            store.writeText(file.absolutePath, "contenu")

            assertEquals("contenu", store.readText(file.absolutePath))
        }

    @Test
    fun `rejette les schémas non fiables`() =
        runTest {
            assertNull(store.readText("content://media/external/1"))
            assertFalse(store.isWritable("content://media/external/1"))
        }

    @Test
    fun `publie le document courant puis l efface`() =
        runTest {
            assertNull(store.currentUri.first())

            val uri = File(directory, "courant.qd").toURI().toString()
            store.saveCurrent(uri, "courant.qd")
            assertEquals(uri, store.currentUri.first())

            store.saveCurrent(null, null)
            assertNull(store.currentUri.first())
        }

    @Test
    fun `juge l ecriture selon le systeme de fichiers`() {
        val existing = File(directory, "existant.qd").apply { writeText("x") }
        val missing = File(directory, "futur.qd")

        assertTrue(store.isWritable(existing.toURI().toString()))
        assertTrue(store.isWritable(missing.toURI().toString()))
        assertFalse(store.isWritable("/intrusif/invalide.qd"))
    }
}
