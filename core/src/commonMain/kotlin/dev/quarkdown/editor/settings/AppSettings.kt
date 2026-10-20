package dev.quarkdown.editor.settings

/**
 * Réglages applicatifs persistés — **plateforme-neutre**.
 *
 * Le stockage (DataStore Preferences) est
 * porté par une implémentation de `SettingsStore` fournie par chaque plateforme ;
 * ces valeurs sont le format commun qu'elle lit et écrit.
 *
 * @property themePreset [THEME_PRESET_DEFAULT] ou [THEME_PRESET_CUSTOM]
 * @property customThemeJson thème custom importé, au format JSON brut du fichier source (null si aucun)
 * @property editorFontId police installée utilisée par l'éditeur (null = monospace système)
 */
data class AppSettings(
    val editorFontSize: Float = DEFAULT_FONT_SIZE,
    val previewDebounceMs: Long = DEFAULT_PREVIEW_DEBOUNCE_MS,
    val useDynamicColor: Boolean = true,
    val editorWordWrap: Boolean = true,
    val autoCloseBrackets: Boolean = true,
    val autoIndent: Boolean = true,
    val minimap: Boolean = false,
    val themePreset: String = THEME_PRESET_DEFAULT,
    val customThemeJson: String? = null,
    val editorFontId: String? = null,
) {
    companion object {
        /** Taille de police par défaut de l'éditeur. */
        const val DEFAULT_FONT_SIZE = 14f

        /** Debounce par défaut de la preview, en millisecondes. */
        const val DEFAULT_PREVIEW_DEBOUNCE_MS = 500L

        /** Preset de thème par défaut (palettes intégrées à l'application). */
        const val THEME_PRESET_DEFAULT = "default"

        /** Preset de thème utilisateur (JSON importé depuis les réglages). */
        const val THEME_PRESET_CUSTOM = "custom"
    }
}

/**
 * Entrée de la liste des documents récents (réglages).
 *
 * @property uri URI du document, null = document interne
 */
data class RecentDocument(
    val id: String,
    val name: String,
    val lastOpened: Long,
    val uri: String? = null,
)
