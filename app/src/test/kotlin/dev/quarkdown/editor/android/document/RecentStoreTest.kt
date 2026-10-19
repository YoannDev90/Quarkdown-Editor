package dev.quarkdown.editor.android.document

import androidx.datastore.preferences.core.edit
import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Tests de [RecentStore] : ajout, suppression, tri, eviction FIFO, max 20.
 * Le DataStore est un singleton partage : on le vide avant chaque test.
 */
@RunWith(RobolectricTestRunner::class)
class RecentStoreTest : QuarkdownTest() {
    private val application get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearDataStore() =
        runTest {
            application.documentDataStore.edit { it.clear() }
        }

    @Test
    fun `add + recents - ajoute et retourne la liste triee`() =
        runTest {
            val store = RecentStore(application)
            store.add(RecentEntry("uri://a", "A", 100))
            store.add(RecentEntry("uri://b", "B", 200))
            store.add(RecentEntry("uri://c", "C", 150))

            val recents = store.recents.first()
            assertEquals(3, recents.size)
            assertEquals("B", recents[0].displayName)
            assertEquals("C", recents[1].displayName)
            assertEquals("A", recents[2].displayName)
        }

    @Test
    fun `add - meme URI remonte en tete sans dupliquer`() =
        runTest {
            val store = RecentStore(application)
            store.add(RecentEntry("uri://a", "A", 100))
            store.add(RecentEntry("uri://b", "B", 200))
            store.add(RecentEntry("uri://a", "A2", 300))

            val recents = store.recents.first()
            assertEquals(2, recents.size)
            assertEquals("A2", recents[0].displayName)
            assertEquals("B", recents[1].displayName)
        }

    @Test
    fun `remove - supprime par URI`() =
        runTest {
            val store = RecentStore(application)
            store.add(RecentEntry("uri://a", "A", 100))
            store.add(RecentEntry("uri://b", "B", 200))

            store.remove("uri://a")

            val recents = store.recents.first()
            assertEquals(1, recents.size)
            assertEquals("B", recents[0].displayName)
        }

    @Test
    fun `add - eviction FIFO au-dela de 20 entrees`() =
        runTest {
            val store = RecentStore(application)
            for (i in 1..25) {
                store.add(RecentEntry("uri://$i", "Doc $i", i.toLong()))
            }

            val recents = store.recents.first()
            assertEquals(20, recents.size)
            assertTrue(recents.none { it.uri == "uri://1" })
            assertTrue(recents.none { it.uri == "uri://5" })
            assertEquals("uri://25", recents[0].uri)
            assertEquals("uri://6", recents.last().uri)
        }

    @Test
    fun `serialize deserialize - roundtrip basique`() =
        runTest {
            val store = RecentStore(application)
            store.add(RecentEntry("content://auth/doc.qd", "doc.qd", 42))

            val recents = store.recents.first()
            assertEquals(1, recents.size)
            assertEquals("content://auth/doc.qd", recents[0].uri)
            assertEquals("doc.qd", recents[0].displayName)
            assertEquals(42L, recents[0].lastOpened)
        }
}
