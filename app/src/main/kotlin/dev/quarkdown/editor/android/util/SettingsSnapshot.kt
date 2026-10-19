package dev.quarkdown.editor.android.util

import dev.quarkdown.editor.settings.AppSettings
import org.json.JSONException
import org.json.JSONObject

/**
 * Exception dédiée à l'échec de parsing d'un fichier de réglages ou de thème.
 * Le message est destiné à l'utilisateur (français).
 */
class SettingsImportException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Instantané des réglages exportables / importables (sauvegarde-restauration).
 *
 * Format JSON versionné, codec manuel via `org.json` : le projet ne transporte
 * pas kotlinx.serialization, et `org.json` est fourni par Robolectric pour les
 * tests unitaires.
 *
 * Volontairement hors du périmètre : `recentDocuments`. C'est une donnée
 * d'usage (historique local de documents ouverts) et non un réglage — l'export
 * ne le contient pas et l'import ne l'efface pas.
 *
 * Tolérances à l'import :
 * - clés inconnues ignorées (compatibilité montante) ;
 * - valeurs hors bornes clampées dans [FONT_SIZE_MIN]..[FONT_SIZE_MAX] et
 *   [DEBOUNCE_MIN_MS]..[DEBOUNCE_MAX_MS] ;
 * - preset de thème inconnu → [SettingsRepository.THEME_PRESET_DEFAULT] ;
 * - preset custom sans thème JSON → ramené à default ;
 * - JSON corrompu ou version non supportée → [SettingsImportException].
 */
data class SettingsSnapshot(
    val version: Int = CURRENT_VERSION,
    val fontSize: Float = SettingsRepository.DEFAULT_FONT_SIZE,
    val previewDebounceMs: Long = SettingsRepository.DEFAULT_PREVIEW_DEBOUNCE_MS,
    val dynamicColor: Boolean = true,
    val wordWrap: Boolean = true,
    val autoClose: Boolean = true,
    val autoIndent: Boolean = true,
    val minimap: Boolean = false,
    val themePreset: String = SettingsRepository.THEME_PRESET_DEFAULT,
    val customThemeJson: String? = null,
) {
    /** Sérialise l'instantané au format JSON (la clé `customThemeJson` est omise si absente). */
    fun toJson(): String =
        JSONObject()
            .apply {
                put(KEY_VERSION, version)
                put(KEY_FONT_SIZE, fontSize.toDouble())
                put(KEY_PREVIEW_DEBOUNCE, previewDebounceMs)
                put(KEY_DYNAMIC_COLOR, dynamicColor)
                put(KEY_WORD_WRAP, wordWrap)
                put(KEY_AUTO_CLOSE, autoClose)
                put(KEY_AUTO_INDENT, autoIndent)
                put(KEY_MINIMAP, minimap)
                put(KEY_THEME_PRESET, themePreset)
                customThemeJson?.let { put(KEY_CUSTOM_THEME, it) }
            }.toString()

    companion object {
        /** Version du format de snapshot supportée à l'export comme à l'import. */
        const val CURRENT_VERSION = 1

        /** borne basse de la taille de police (sp), alignée sur le slider des réglages. */
        const val FONT_SIZE_MIN = 10f

        /** borne haute de la taille de police (sp), alignée sur le slider des réglages. */
        const val FONT_SIZE_MAX = 24f

        /**borne basse du debounce de preview (ms). */
        const val DEBOUNCE_MIN_MS = 100L

        /** borne haute du debounce de preview (ms). */
        const val DEBOUNCE_MAX_MS = 5_000L

        private const val KEY_VERSION = "version"
        private const val KEY_FONT_SIZE = "fontSize"
        private const val KEY_PREVIEW_DEBOUNCE = "previewDebounceMs"
        private const val KEY_DYNAMIC_COLOR = "dynamicColor"
        private const val KEY_WORD_WRAP = "wordWrap"
        private const val KEY_AUTO_CLOSE = "autoClose"
        private const val KEY_AUTO_INDENT = "autoIndent"
        private const val KEY_MINIMAP = "minimap"
        private const val KEY_THEME_PRESET = "themePreset"
        private const val KEY_CUSTOM_THEME = "customThemeJson"

        /** Construit un instantané à partir de l'état courant des réglages. */
        fun from(settings: AppSettings): SettingsSnapshot =
            SettingsSnapshot(
                fontSize = settings.editorFontSize,
                previewDebounceMs = settings.previewDebounceMs,
                dynamicColor = settings.useDynamicColor,
                wordWrap = settings.editorWordWrap,
                autoClose = settings.autoCloseBrackets,
                autoIndent = settings.autoIndent,
                minimap = settings.minimap,
                themePreset = settings.themePreset,
                customThemeJson = settings.customThemeJson,
            )

        /**
         * Parse un instantané depuis du JSON.
         *
         * @throws [SettingsImportException] si le JSON est corrompu ou si la
         * version déclarée n'est pas supportée.
         */
        fun fromJson(json: String): SettingsSnapshot {
            val root =
                try {
                    JSONObject(json)
                } catch (e: JSONException) {
                    throw SettingsImportException("Fichier de réglages illisible (JSON invalide)", e)
                }

            val version = root.optInt(KEY_VERSION, CURRENT_VERSION)
            if (version < 1 || version > CURRENT_VERSION) {
                throw SettingsImportException("Version de sauvegarde non prise en charge ($version)")
            }

            val fontSize =
                root
                    .optDouble(KEY_FONT_SIZE, SettingsRepository.DEFAULT_FONT_SIZE.toDouble())
                    .toFloat()
                    .coerceIn(FONT_SIZE_MIN, FONT_SIZE_MAX)
            val debounce =
                root
                    .optLong(KEY_PREVIEW_DEBOUNCE, SettingsRepository.DEFAULT_PREVIEW_DEBOUNCE_MS)
                    .coerceIn(DEBOUNCE_MIN_MS, DEBOUNCE_MAX_MS)
            val customThemeJson = root.optString(KEY_CUSTOM_THEME, "").takeIf { it.isNotBlank() }
            val declaredPreset = root.optString(KEY_THEME_PRESET, SettingsRepository.THEME_PRESET_DEFAULT)
            val themePreset =
                when {
                    declaredPreset == SettingsRepository.THEME_PRESET_CUSTOM &&
                        customThemeJson != null -> SettingsRepository.THEME_PRESET_CUSTOM
                    declaredPreset == SettingsRepository.THEME_PRESET_DEFAULT ->
                        SettingsRepository.THEME_PRESET_DEFAULT
                    // Preset inconnu, ou custom orphelin sans thème importé.
                    else -> SettingsRepository.THEME_PRESET_DEFAULT
                }

            return SettingsSnapshot(
                version = CURRENT_VERSION,
                fontSize = fontSize,
                previewDebounceMs = debounce,
                dynamicColor = root.optBoolean(KEY_DYNAMIC_COLOR, true),
                wordWrap = root.optBoolean(KEY_WORD_WRAP, true),
                autoClose = root.optBoolean(KEY_AUTO_CLOSE, true),
                autoIndent = root.optBoolean(KEY_AUTO_INDENT, true),
                minimap = root.optBoolean(KEY_MINIMAP, false),
                themePreset = themePreset,
                customThemeJson = customThemeJson,
            )
        }
    }
}
