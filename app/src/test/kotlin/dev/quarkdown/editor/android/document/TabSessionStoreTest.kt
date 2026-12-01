package dev.quarkdown.editor.android.document

import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.document.PersistedSession
import dev.quarkdown.editor.document.PersistedTab
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Tests de [TabSessionStore] : écriture atomique et relecture. */
@RunWith(RobolectricTestRunner::class)
class TabSessionStoreTest : QuarkdownTest() {
    private lateinit var store: TabSessionStore
    private lateinit var file: File

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        store = TabSessionStore(context)
        file = File(context.filesDir, "tab_session.txt")
        file.delete()
    }

    @Test
    fun `sans fichier - null`() =
        runTest {
            assertNull(store.load())
        }

    @Test
    fun `save puis load - session identique`() =
        runTest {
            val session =
                PersistedSession(
                    activeIndex = 1,
                    tabs =
                        listOf(
                            PersistedTab("content://a", "a.qd", null, 1, 2),
                            PersistedTab(null, "brouillon", "texte", 0, 4),
                        ),
                )
            store.save(session)
            assertEquals(session, store.load())
        }

    @Test
    fun `fichier corrompu - null`() =
        runTest {
            file.writeText("pas une session")
            assertNull(store.load())
        }

    @Test
    fun `clear - efface la session`() =
        runTest {
            store.save(PersistedSession(0, listOf(PersistedTab(null, "x", "", 0, 0))))
            store.clear()
            assertNull(store.load())
        }
}
