package dev.quarkdown.editor.android.util

import dev.quarkdown.editor.android.QuarkdownTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tests du codec de sauvegarde des réglages ([SettingsSnapshot]).
 * Robolectric fournit `org.json`, absent du JVM simple.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsSnapshotTest : QuarkdownTest() {
    private fun fullSnapshot() =
        SettingsSnapshot(
            version = SettingsSnapshot.CURRENT_VERSION,
            fontSize = 18f,
            previewDebounceMs = 250L,
            dynamicColor = false,
            wordWrap = false,
            autoClose = false,
            autoIndent = false,
            minimap = true,
            themePreset = SettingsRepository.THEME_PRESET_CUSTOM,
            customThemeJson = """{"name":"Néon","light":{"primary":"#FF00FF"}}""",
        )

    // --- Round-trip ---

    @Test
    fun `toJson puis fromJson - round-trip complet`() {
        val original = fullSnapshot()
        val restored = SettingsSnapshot.fromJson(original.toJson())

        assertEquals(original, restored)
    }

    @Test
    fun `toJson - omet customThemeJson absent`() {
        val json = SettingsSnapshot().toJson()

        assertFalse(json.contains(SettingsRepository.THEME_PRESET_CUSTOM))
        val root = JSONObject(json)
        assertFalse(root.has("customThemeJson"))
    }

    @Test
    fun `toJson - déclare la version courante`() {
        assertEquals(
            SettingsSnapshot.CURRENT_VERSION,
            JSONObject(SettingsSnapshot().toJson()).getInt("version"),
        )
    }

    // --- Valeurs par défaut / JSON partiel ---

    @Test
    fun `fromJson - JSON partiel applique les défauts`() {
        val restored = SettingsSnapshot.fromJson("""{"fontSize": 20}""")

        assertEquals(20f, restored.fontSize)
        assertEquals(SettingsRepository.DEFAULT_PREVIEW_DEBOUNCE_MS, restored.previewDebounceMs)
        assertTrue(restored.dynamicColor)
        assertTrue(restored.wordWrap)
        assertTrue(restored.autoClose)
        assertTrue(restored.autoIndent)
        assertFalse(restored.minimap)
        assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, restored.themePreset)
        assertNull(restored.customThemeJson)
    }

    @Test
    fun `fromJson - objet vide = snapshot par défaut`() {
        assertEquals(SettingsSnapshot(), SettingsSnapshot.fromJson("{}"))
    }

    // --- Tolérances ---

    @Test
    fun `fromJson - clés inconnues ignorées`() {
        val restored =
            SettingsSnapshot.fromJson(
                """{"fontSize": 16, "inconnue": {"x": 1}, "autre": [1,2,3]}""",
            )

        assertEquals(16f, restored.fontSize)
    }

    @Test
    fun `fromJson - valeurs hors bornes clampées`() {
        val restored =
            SettingsSnapshot.fromJson(
                """{"fontSize": 999, "previewDebounceMs": 1}""",
            )

        assertEquals(SettingsSnapshot.FONT_SIZE_MAX, restored.fontSize)
        assertEquals(SettingsSnapshot.DEBOUNCE_MIN_MS, restored.previewDebounceMs)
    }

    @Test
    fun `fromJson - valeurs sous les bornes clampées`() {
        val restored =
            SettingsSnapshot.fromJson(
                """{"fontSize": 1, "previewDebounceMs": 999999}""",
            )

        assertEquals(SettingsSnapshot.FONT_SIZE_MIN, restored.fontSize)
        assertEquals(SettingsSnapshot.DEBOUNCE_MAX_MS, restored.previewDebounceMs)
    }

    @Test
    fun `fromJson - preset de thème inconnu tombe sur default`() {
        val restored = SettingsSnapshot.fromJson("""{"themePreset": "arc-en-ciel"}""")

        assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, restored.themePreset)
    }

    @Test
    fun `fromJson - preset custom orphelin sans thème ramené à default`() {
        val restored = SettingsSnapshot.fromJson("""{"themePreset": "custom"}""")

        assertEquals(SettingsRepository.THEME_PRESET_DEFAULT, restored.themePreset)
        assertNull(restored.customThemeJson)
    }

    @Test
    fun `fromJson - preset custom conserve le JSON du thème`() {
        val restored =
            SettingsSnapshot.fromJson(
                """{"themePreset": "custom", "customThemeJson": "{\"name\":\"Néon\"}"}""",
            )

        assertEquals(SettingsRepository.THEME_PRESET_CUSTOM, restored.themePreset)
        assertEquals("""{"name":"Néon"}""", restored.customThemeJson)
    }

    // --- Erreurs ---

    @Test
    fun `fromJson - JSON corrompu lève SettingsImportException`() {
        val error =
            assertThrows(SettingsImportException::class.java) {
                SettingsSnapshot.fromJson("{ceci n'est pas du json")
            }

        assertTrue(error.message!!.contains("JSON invalide"))
    }

    @Test
    fun `fromJson - JSON non objet lève SettingsImportException`() {
        assertThrows(SettingsImportException::class.java) {
            SettingsSnapshot.fromJson("\"juste une chaîne\"")
        }
    }

    @Test
    fun `fromJson - version non supportée lève SettingsImportException`() {
        val error =
            assertThrows(SettingsImportException::class.java) {
                SettingsSnapshot.fromJson("""{"version": 99}""")
            }

        assertTrue(error.message!!.contains("99"))
    }
}
