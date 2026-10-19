package dev.quarkdown.editor.android.ui.theme

import androidx.compose.ui.graphics.Color
import dev.quarkdown.editor.android.QuarkdownTest
import dev.quarkdown.editor.android.util.SettingsImportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Tests du parsing et de l'application du thème custom importé. */
@RunWith(RobolectricTestRunner::class)
class CustomThemeTest : QuarkdownTest() {
    // --- Parsing ---

    @Test
    fun `fromJson - thème complet parse les 10 rôles par variante`() {
        val theme =
            CustomTheme.fromJson(
                """
                {
                  "name": "Néon",
                  "light": {
                    "primary": "#112233",
                    "onPrimary": "#445566",
                    "primaryContainer": "#778899",
                    "onPrimaryContainer": "#AABBCC",
                    "secondary": "#123456",
                    "tertiary": "#654321",
                    "surface": "#F0F0F0",
                    "onSurface": "#0F0F0F",
                    "background": "#FFFFFF",
                    "error": "#FF0000"
                  },
                  "dark": { "primary": "#98C1D9" }
                }
                """.trimIndent(),
            )

        assertEquals("Néon", theme.name)
        assertEquals(Color(0xFF112233), theme.light.primary)
        assertEquals(Color(0xFF445566), theme.light.onPrimary)
        assertEquals(Color(0xFF778899), theme.light.primaryContainer)
        assertEquals(Color(0xFFAABBCC), theme.light.onPrimaryContainer)
        assertEquals(Color(0xFF123456), theme.light.secondary)
        assertEquals(Color(0xFF654321), theme.light.tertiary)
        assertEquals(Color(0xFFF0F0F0), theme.light.surface)
        assertEquals(Color(0xFF0F0F0F), theme.light.onSurface)
        assertEquals(Color(0xFFFFFFFF), theme.light.background)
        assertEquals(Color(0xFFFF0000), theme.light.error)
        assertEquals(Color(0xFF98C1D9), theme.dark.primary)
        assertNull(theme.dark.surface)
    }

    @Test
    fun `fromJson - variante absente laisse des couleurs nulles`() {
        val theme = CustomTheme.fromJson("""{"name": "Vide", "light": {}}""")

        assertEquals("Vide", theme.name)
        assertEquals(CustomTheme.Colors(), theme.light)
        assertEquals(CustomTheme.Colors(), theme.dark)
    }

    @Test
    fun `fromJson - nom absent reçoit un défaut`() {
        assertEquals("Thème importé", CustomTheme.fromJson("{}").name)
    }

    @Test
    fun `fromJson - format ARGB huit chiffres accepté`() {
        val theme = CustomTheme.fromJson("""{"light": {"primary": "#80112233"}}""")

        assertEquals(Color(0x80112233), theme.light.primary)
    }

    @Test
    fun `fromJson - couleur mal formée lève SettingsImportException`() {
        val error =
            assertThrows(SettingsImportException::class.java) {
                CustomTheme.fromJson("""{"light": {"primary": "rouge"}}""")
            }

        assertTrue(error.message!!.contains("primary"))
    }

    @Test
    fun `fromJson - JSON corrompu lève SettingsImportException`() {
        assertThrows(SettingsImportException::class.java) {
            CustomTheme.fromJson("{pas du json")
        }
    }

    @Test
    fun `fromJsonOrNull - JSON corrompu renvoie null sans lever`() {
        assertNull(CustomTheme.fromJsonOrNull("{pas du json"))
    }

    // --- Application aux ColorScheme ---

    @Test
    fun `toLightScheme - les rôles importés remplacent le fallback`() {
        val theme =
            CustomTheme.fromJson(
                """{"light": {"primary": "#112233", "surface": "#ABCDEF"}}""",
            )

        val scheme = theme.toLightScheme(fallbackLight())

        assertEquals(Color(0xFF112233), scheme.primary)
        assertEquals(Color(0xFFABCDEF), scheme.surface)
        // Rôle non renseigné → valeur du fallback.
        assertEquals(fallbackLight().error, scheme.error)
    }

    @Test
    fun `toDarkScheme - variante sombre appliquée`() {
        val theme = CustomTheme.fromJson("""{"dark": {"primary": "#98C1D9"}}""")

        val scheme = theme.toDarkScheme(fallbackDark())

        assertEquals(Color(0xFF98C1D9), scheme.primary)
        assertEquals(fallbackDark().background, scheme.background)
    }

    // --- Aperçu ---

    @Test
    fun `themeSwatches - thème null rend la palette built-in`() {
        val light = themeSwatches(custom = null, dark = false)
        val dark = themeSwatches(custom = null, dark = true)

        assertEquals(5, light.size)
        assertEquals(5, dark.size)
        assertTrue(light != dark)
    }

    @Test
    fun `themeSwatches - thème importé reflète les rôles renseignés`() {
        val theme = CustomTheme.fromJson("""{"light": {"primary": "#112233"}}""")

        val swatches = themeSwatches(custom = theme, dark = false)

        assertEquals(Color(0xFF112233), swatches.first())
    }

    // --- Helpers ---

    /**
     * Repli minimal : en production c'est la palette built-in de Theme.kt
     * (interne au module), ici un ColorScheme de secours suffit pour vérifier
     * que les rôles absents sont complétés par le fallback.
     */
    private fun fallbackLight() =
        androidx.compose.material3.lightColorScheme(
            primary = Color(0xFF3D5A80),
            surface = Color.White,
            error = Color(0xFFB00020),
            background = Color(0xFFF7F9FC),
        )

    private fun fallbackDark() =
        androidx.compose.material3.darkColorScheme(
            primary = Color(0xFF98C1D9),
            surface = Color(0xFF243447),
            error = Color(0xFFCF6679),
            background = Color(0xFF1B2733),
        )
}
