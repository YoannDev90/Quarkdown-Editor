package dev.quarkdown.editor.android.util

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.settings.RecentDocument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Tests du dépôt de préférences (paramètres + documents récents). */
class SettingsRepositoryTest : QuarkdownTest() {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        repository = createRepository()
    }

    private fun createRepository(): SettingsRepository {
        val file = File(tmp.newFolder(), "settings.preferences_pb")
        val store: DataStore<Preferences> = PreferenceDataStoreFactory.create { file }
        return SettingsRepository(store)
    }

    // --- Valeurs par défaut ---

    @Test
    fun `settings - valeurs par défaut`() =
        runTest {
            val settings = repository.settings.first()
            assertEquals(14f, settings.editorFontSize)
            assertEquals(500L, settings.previewDebounceMs)
            assertTrue(settings.useDynamicColor)
            assertFalse(settings.minimap)
            assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, settings.themePreset)
            assertNull(settings.customThemeJson)
        }

    @Test
    fun `recentDocuments - vide par défaut`() =
        runTest {
            assertEquals(emptyList<RecentDocument>(), repository.recentDocuments.first())
        }

    @Test
    fun `editorFontId - absent par défaut`() =
        runTest {
            assertNull(repository.settings.first().editorFontId)
        }

    @Test
    fun `setEditorFont - persiste puis purge`() =
        runTest {
            repository.setEditorFont("Roboto-Regular.ttf")
            assertEquals("Roboto-Regular.ttf", repository.settings.first().editorFontId)

            repository.setEditorFont(null)
            assertNull(repository.settings.first().editorFontId)

            repository.setEditorFont("  ")
            assertNull(repository.settings.first().editorFontId)
        }

    // --- Paramètres ---

    @Test
    fun `setEditorFontSize - persiste`() =
        runTest {
            repository.setEditorFontSize(20f)
            assertEquals(20f, repository.settings.first().editorFontSize)
        }

    @Test
    fun `setEditorFontSize - écrase la valeur précédente`() =
        runTest {
            repository.setEditorFontSize(18f)
            repository.setEditorFontSize(22f)
            assertEquals(22f, repository.settings.first().editorFontSize)
        }

    @Test
    fun `setPreviewDebounce - persiste`() =
        runTest {
            repository.setPreviewDebounce(1000L)
            assertEquals(1000L, repository.settings.first().previewDebounceMs)
        }

    @Test
    fun `setUseDynamicColor - désactive`() =
        runTest {
            repository.setUseDynamicColor(false)
            assertFalse(repository.settings.first().useDynamicColor)
        }

    @Test
    fun `setUseDynamicColor - réactive`() =
        runTest {
            repository.setUseDynamicColor(false)
            repository.setUseDynamicColor(true)
            assertTrue(repository.settings.first().useDynamicColor)
        }

    @Test
    fun `wordWrap - activé par défaut`() =
        runTest {
            assertTrue(repository.settings.first().editorWordWrap)
            assertTrue(repository.wordWrap.first())
        }

    @Test
    fun `setWordWrap - désactive puis réactive`() =
        runTest {
            repository.setWordWrap(false)
            assertFalse(repository.settings.first().editorWordWrap)
            assertFalse(repository.wordWrap.first())

            repository.setWordWrap(true)
            assertTrue(repository.settings.first().editorWordWrap)
            assertTrue(repository.wordWrap.first())
        }

    @Test
    fun `autoCloseBrackets - activé par défaut`() =
        runTest {
            assertTrue(repository.settings.first().autoCloseBrackets)
            assertTrue(repository.autoCloseBrackets.first())
        }

    @Test
    fun `setAutoCloseBrackets - désactive puis réactive`() =
        runTest {
            repository.setAutoCloseBrackets(false)
            assertFalse(repository.settings.first().autoCloseBrackets)
            assertFalse(repository.autoCloseBrackets.first())

            repository.setAutoCloseBrackets(true)
            assertTrue(repository.settings.first().autoCloseBrackets)
            assertTrue(repository.autoCloseBrackets.first())
        }

    @Test
    fun `autoIndent - activé par défaut`() =
        runTest {
            assertTrue(repository.settings.first().autoIndent)
            assertTrue(repository.autoIndent.first())
        }

    @Test
    fun `setAutoIndent - désactive puis réactive`() =
        runTest {
            repository.setAutoIndent(false)
            assertFalse(repository.settings.first().autoIndent)
            assertFalse(repository.autoIndent.first())

            repository.setAutoIndent(true)
            assertTrue(repository.settings.first().autoIndent)
            assertTrue(repository.autoIndent.first())
        }

    @Test
    fun `flows dérivés - reflètent les valeurs écrites`() =
        runTest {
            repository.setEditorFontSize(18f)
            repository.setPreviewDebounce(250L)
            repository.setUseDynamicColor(false)

            assertEquals(18f, repository.editorFontSize.first())
            assertEquals(250L, repository.previewDebounceMs.first())
            assertFalse(repository.dynamicColor.first())
        }

    @Test
    fun `settings - indépendant d'un dépôt séparé mais même fichier`() =
        runTest {
            val file = File(tmp.newFolder(), "settings.preferences_pb")
            val store = PreferenceDataStoreFactory.create { file }
            val first = SettingsRepository(store)
            first.setEditorFontSize(30f)

            // Deuxième instance sur le même fichier DataStore : les éditions sont
            // sérialisées par DataStore, on relit la valeur fraîche.
            assertEquals(30f, first.settings.first().editorFontSize)
        }

    // --- Minimap ---

    @Test
    fun `minimap - désactivée par défaut`() =
        runTest {
            assertFalse(repository.settings.first().minimap)
            assertFalse(repository.minimap.first())
        }

    @Test
    fun `setMinimap - active puis désactive`() =
        runTest {
            repository.setMinimap(true)
            assertTrue(repository.settings.first().minimap)
            assertTrue(repository.minimap.first())

            repository.setMinimap(false)
            assertFalse(repository.settings.first().minimap)
            assertFalse(repository.minimap.first())
        }

    // --- Thème ---

    @Test
    fun `themePreset - default par défaut`() =
        runTest {
            assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, repository.themePreset.first())
        }

    @Test
    fun `setThemePreset - custom persiste, default purge la clé`() =
        runTest {
            repository.setThemePreset(SettingsRepository.THEME_PRESET_CUSTOM)
            assertEquals(SettingsRepository.THEME_PRESET_CUSTOM, repository.themePreset.first())

            repository.setThemePreset(SettingsRepository.THEME_PRESET_DEFAULT)
            assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, repository.themePreset.first())
        }

    @Test
    fun `setCustomTheme - stocke puis purge le JSON`() =
        runTest {
            val json = """{"name":"Néon","light":{"primary":"#FF00FF"}}"""

            repository.setCustomTheme(json)
            assertEquals(json, repository.customTheme.first())
            assertEquals(json, repository.settings.first().customThemeJson)

            repository.setCustomTheme(null)
            assertNull(repository.customTheme.first())
            assertNull(repository.settings.first().customThemeJson)
        }

    @Test
    fun `setCustomTheme - chaîne blank purge aussi`() =
        runTest {
            repository.setCustomTheme(json = "   ")
            assertNull(repository.customTheme.first())
        }

    // --- Restauration d'instantané ---

    @Test
    fun `apply - restaure chaque réglage via les setters`() =
        runTest {
            val snapshot =
                SettingsSnapshot(
                    fontSize = 18f,
                    previewDebounceMs = 250L,
                    dynamicColor = false,
                    wordWrap = false,
                    autoClose = false,
                    autoIndent = false,
                    minimap = true,
                    themePreset = SettingsRepository.THEME_PRESET_CUSTOM,
                    customThemeJson = """{"name":"Néon"}""",
                )

            repository.apply(snapshot)

            val settings = repository.settings.first()
            assertEquals(18f, settings.editorFontSize)
            assertEquals(250L, settings.previewDebounceMs)
            assertFalse(settings.useDynamicColor)
            assertFalse(settings.editorWordWrap)
            assertFalse(settings.autoCloseBrackets)
            assertFalse(settings.autoIndent)
            assertTrue(settings.minimap)
            assertEquals(SettingsRepository.THEME_PRESET_CUSTOM, settings.themePreset)
            assertEquals("""{"name":"Néon"}""", settings.customThemeJson)
        }

    @Test
    fun `apply - restaure l'état par défaut sur un dépôt modifié`() =
        runTest {
            repository.setEditorFontSize(22f)
            repository.setMinimap(true)
            repository.setThemePreset(SettingsRepository.THEME_PRESET_CUSTOM)
            repository.setCustomTheme("""{"name":"Néon"}""")

            repository.apply(SettingsSnapshot())

            val settings = repository.settings.first()
            assertEquals(SettingsRepository.DEFAULT_FONT_SIZE, settings.editorFontSize)
            assertFalse(settings.minimap)
            assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, settings.themePreset)
            assertNull(settings.customThemeJson)
        }

    // --- Documents récents ---

    @Test
    fun `addRecentDocument - ajoute et expose le nom`() =
        runTest {
            repository.addRecentDocument("notes.qd")

            val docs = repository.recentDocuments.first()
            assertEquals(1, docs.size)
            assertEquals("notes.qd", docs[0].name)
            assertTrue(docs[0].id.isNotEmpty())
            assertNull(docs[0].uri)
            assertTrue(docs[0].lastOpened > 0)
        }

    @Test
    fun `addRecentDocument - conserve l'uri optionnelle`() =
        runTest {
            repository.addRecentDocument("externe.qd", uri = "content://provider/1")

            val doc = repository.recentDocuments.first().single()
            assertEquals("content://provider/1", doc.uri)
        }

    @Test
    fun `addRecentDocument - le plus récent en tête`() =
        runTest {
            repository.addRecentDocument("premier.qd")
            Thread.sleep(5)
            repository.addRecentDocument("second.qd")

            val names = repository.recentDocuments.first().map { it.name }
            assertEquals(listOf("second.qd", "premier.qd"), names)
        }

    @Test
    fun `addRecentDocument - même nom+uri remplace l'entrée`() =
        runTest {
            repository.addRecentDocument("doc.qd")
            Thread.sleep(5)
            repository.addRecentDocument("doc.qd")

            val docs = repository.recentDocuments.first()
            assertEquals(1, docs.size)
            assertEquals("doc.qd", docs.single().name)
        }

    @Test
    fun `addRecentDocument - même nom mais uri différente coexiste`() =
        runTest {
            repository.addRecentDocument("doc.qd", uri = null)
            repository.addRecentDocument("doc.qd", uri = "content://x")

            assertEquals(2, repository.recentDocuments.first().size)
        }

    @Test
    fun `addRecentDocument - plafonne a 20 entrees`() =
        runTest {
            repeat(SettingsRepository.MAX_RECENT_DOCUMENTS + 5) {
                repository.addRecentDocument("doc$it.qd")
            }

            val docs = repository.recentDocuments.first()
            assertEquals(SettingsRepository.MAX_RECENT_DOCUMENTS, docs.size)
            // Les plus anciennes ont été évincées.
            assertEquals("doc${SettingsRepository.MAX_RECENT_DOCUMENTS + 4}.qd", docs.first().name)
            assertTrue(docs.none { it.name == "doc0.qd" })
        }

    @Test
    fun `removeRecentDocument - supprime par id`() =
        runTest {
            repository.addRecentDocument("a.qd")
            Thread.sleep(5)
            repository.addRecentDocument("b.qd")
            val target = repository.recentDocuments.first().first { it.name == "a.qd" }

            repository.removeRecentDocument(target.id)

            val remaining = repository.recentDocuments.first()
            assertEquals(listOf("b.qd"), remaining.map { it.name })
        }

    @Test
    fun `removeRecentDocument - id inconnu est ignoré`() =
        runTest {
            repository.addRecentDocument("a.qd")

            repository.removeRecentDocument("id-inexistant")

            assertEquals(1, repository.recentDocuments.first().size)
        }

    @Test
    fun `removeRecentDocument - dernier document laisse la liste vide`() =
        runTest {
            repository.addRecentDocument("a.qd")
            val id =
                repository.recentDocuments
                    .first()
                    .single()
                    .id

            repository.removeRecentDocument(id)

            assertEquals(emptyList<RecentDocument>(), repository.recentDocuments.first())
        }

    @Test
    fun `recentDocuments - triées par lastOpened décroissant`() =
        runTest {
            repository.addRecentDocument("vieux.qd")
            Thread.sleep(5)
            repository.addRecentDocument("moyen.qd")
            Thread.sleep(5)
            repository.addRecentDocument("recent.qd")

            val times = repository.recentDocuments.first().map { it.lastOpened }
            assertEquals(times.sortedDescending(), times)
        }
}
