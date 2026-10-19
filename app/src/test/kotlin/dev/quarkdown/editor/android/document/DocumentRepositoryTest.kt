package dev.quarkdown.editor.android.document

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.fakes.RoboCursor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Tests de [DocumentRepository] : persistance URI/nom dans le DataStore.
 * Le DataStore est un singleton partage : on le vide avant chaque test.
 */
@RunWith(RobolectricTestRunner::class)
class DocumentRepositoryTest : QuarkdownTest() {
    private val application get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearDataStore() =
        runTest {
            application.documentDataStore.edit { it.clear() }
        }

    @Test
    fun `saveUri + uriFlow - persiste et relit l URI`() =
        runTest {
            val repo = DocumentRepository(application)
            assertNull(repo.uriFlow.first())

            repo.saveUri("content://auth/doc.qd", "doc.qd")

            assertEquals("content://auth/doc.qd", repo.uriFlow.first())
            assertEquals("doc.qd", repo.displayNameFlow.first())
        }

    @Test
    fun `saveUri null - efface l entree`() =
        runTest {
            val repo = DocumentRepository(application)
            repo.saveUri("content://auth/doc.qd", "doc.qd")
            repo.saveUri(null, null)

            assertNull(repo.uriFlow.first())
            assertNull(repo.displayNameFlow.first())
        }

    @Test
    fun `readText file - lit un fichier local`() =
        runTest {
            val repo = DocumentRepository(application)
            val file = File(application.cacheDir, "test.qd")
            file.writeText("# Hello")

            val uri = Uri.fromFile(file)
            assertEquals("# Hello", repo.readText(uri))
        }

    @Test
    fun `writeText file - ecrit et tronque`() =
        runTest {
            val repo = DocumentRepository(application)
            val file = File(application.cacheDir, "write.qd")
            file.writeText("ancien contenu plus long")

            val uri = Uri.fromFile(file)
            repo.writeText(uri, "nouveau")

            assertEquals("nouveau", file.readText())
        }

    @Test
    fun `queryDisplayName file - retourne lastPathSegment`() =
        runTest {
            val repo = DocumentRepository(application)
            val file = File(application.cacheDir, "named.qd")
            file.writeText("x")

            val uri = Uri.fromFile(file)
            assertEquals("named.qd", repo.queryDisplayName(uri))
        }

    // ── content:// (SAF réel, via ShadowContentResolver) ────────────────────

    @Test
    fun `readText content - lit le flux enregistre par le ContentResolver`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/read.qd")
            shadowOf(application.contentResolver)
                .registerInputStream(uri, ByteArrayInputStream("# Contenu SAF".toByteArray()))

            assertEquals("# Contenu SAF", repo.readText(uri))
        }

    @Test
    fun `readText content - flux absent leve une erreur SAF`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/absent.qd")

            // Comme sur Android réel : openInputStream échoue sans flux enregistré.
            org.junit.Assert.assertThrows(Exception::class.java) { repo.readText(uri) }
        }

    @Test
    fun `writeText content - ecrit sur le flux du ContentResolver`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/write.qd")
            val writes = mutableListOf<String>()
            shadowOf(application.contentResolver).registerOutputStreamSupplier(uri) {
                object : java.io.OutputStream() {
                    private val buffer = ByteArrayOutputStream()

                    override fun write(b: Int) = buffer.write(b)

                    override fun write(
                        b: ByteArray,
                        off: Int,
                        len: Int,
                    ) = buffer.write(b, off, len)

                    override fun close() {
                        writes += buffer.toString("UTF-8")
                    }
                }
            }

            repo.writeText(uri, "nouveau contenu")

            assertEquals(listOf("nouveau contenu"), writes)
        }

    @Test
    fun `queryDisplayName content - resout OpenableColumns DISPLAY_NAME`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/named.qd")
            val cursor =
                RoboCursor().apply {
                    setColumnNames(listOf(OpenableColumns.DISPLAY_NAME))
                    setResults(arrayOf(arrayOf("named.qd")))
                }
            shadowOf(application.contentResolver).setCursor(uri, cursor)

            assertEquals("named.qd", repo.queryDisplayName(uri))
        }

    @Test
    fun `takePersistablePermission - content sans provider ne leve pas`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/perm.qd")

            repo.takePersistablePermission(uri)
        }

    // ── isWritable (lecture seule SAF) ──────────────────────────────────────

    @Test
    fun `isWritable file - toujours vrai`() =
        runTest {
            val repo = DocumentRepository(application)

            assertTrue(repo.isWritable(Uri.fromFile(File(application.cacheDir, "rw.qd"))))
        }

    @Test
    fun `isWritable content - sans grant - vrai par defaut`() =
        runTest {
            val repo = DocumentRepository(application)

            assertTrue(repo.isWritable(Uri.parse("content://auth/rw.qd")))
        }

    @Test
    fun `isWritable content - grant persiste en lecture seule - faux`() =
        runTest {
            val repo = DocumentRepository(application)
            val uri = Uri.parse("content://auth/ro.qd")
            application.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )

            assertFalse(repo.isWritable(uri))
        }
}
