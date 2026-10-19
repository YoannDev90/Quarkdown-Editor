package dev.quarkdown.editor.platform

import dev.quarkdown.editor.settings.AppSettings
import dev.quarkdown.editor.settings.RecentDocument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PrefsSettingsStoreTest {
    private val nodePath = "dev/quarkdown/editor-test/${UUID.randomUUID()}"
    private val node = Preferences.userRoot().node(nodePath)
    private val store = PrefsSettingsStore(node)

    @AfterTest
    fun tearDown() {
        node.removeNode()
    }

    @Test
    fun `valeurs par defaut si le noeud est vide`() =
        runTest {
            assertEquals(AppSettings(), store.settings.first())
            assertEquals(emptyList<RecentDocument>(), store.recentDocuments.first())
        }

    @Test
    fun `chaque reglage ecrit puis se relit dans une nouvelle instance`() =
        runTest {
            store.setEditorFontSize(18f)
            store.setPreviewDebounce(250L)
            store.setUseDynamicColor(false)
            store.setWordWrap(false)
            store.setAutoCloseBrackets(false)
            store.setAutoIndent(false)
            store.setMinimap(true)
            store.setThemePreset(AppSettings.THEME_PRESET_CUSTOM)
            store.setCustomTheme("""{"accent":"#ff0000"}""")

            val reloaded = PrefsSettingsStore(node).settings.first()
            assertEquals(18f, reloaded.editorFontSize)
            assertEquals(250L, reloaded.previewDebounceMs)
            assertEquals(false, reloaded.useDynamicColor)
            assertEquals(false, reloaded.editorWordWrap)
            assertEquals(false, reloaded.autoCloseBrackets)
            assertEquals(false, reloaded.autoIndent)
            assertEquals(true, reloaded.minimap)
            assertEquals(AppSettings.THEME_PRESET_CUSTOM, reloaded.themePreset)
            assertEquals("""{"accent":"#ff0000"}""", reloaded.customThemeJson)
        }

    @Test
    fun `le preset par defaut purge la cle persistee`() =
        runTest {
            store.setThemePreset(AppSettings.THEME_PRESET_CUSTOM)
            store.setThemePreset(AppSettings.THEME_PRESET_DEFAULT)

            assertEquals(
                AppSettings.THEME_PRESET_DEFAULT,
                PrefsSettingsStore(node).settings.first().themePreset,
            )
        }

    @Test
    fun `un theme nul ou vide est purge`() =
        runTest {
            store.setCustomTheme("{}")
            store.setCustomTheme("   ")

            assertNull(PrefsSettingsStore(node).settings.first().customThemeJson)
        }

    @Test
    fun `les recents passent en tete sans doublon`() =
        runTest {
            store.addRecentDocument("a.qd", uri = "file://a")
            store.addRecentDocument("b.qd", uri = "file://b")
            store.addRecentDocument("a.qd", uri = "file://a")

            assertEquals(
                listOf("a.qd", "b.qd"),
                store.recentDocuments.first().map { it.name },
            )
            assertEquals(
                listOf("a.qd", "b.qd"),
                PrefsSettingsStore(node).recentDocuments.first().map { it.name },
            )
        }

    @Test
    fun `les recents sont plafonnes a 20 entrees`() =
        runTest {
            repeat(25) { store.addRecentDocument("doc$it.qd") }

            val recents = store.recentDocuments.first()
            assertEquals(20, recents.size)
            assertEquals("doc24.qd", recents.first().name)
            assertEquals("doc5.qd", recents.last().name)
        }

    @Test
    fun `supprime un recent par identifiant`() =
        runTest {
            store.addRecentDocument("a.qd")
            val id =
                store.recentDocuments
                    .first()
                    .single()
                    .id

            store.removeRecentDocument(id)

            assertEquals(emptyList<RecentDocument>(), store.recentDocuments.first())
        }
}
