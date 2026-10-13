package com.quarkdown.android.document

import android.net.Uri
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests de [DocumentRepository] : persistance URI/nom dans le DataStore.
 * Le DataStore est un singleton partage : on le vide avant chaque test.
 */
@RunWith(RobolectricTestRunner::class)
class DocumentRepositoryTest {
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
}
