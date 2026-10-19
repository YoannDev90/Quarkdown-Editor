package dev.quarkdown.editor.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.quarkdown.editor.android.util.SettingsImportException
import org.json.JSONException
import org.json.JSONObject

/**
 * Thème de couleurs importable par l'utilisateur (preset `custom`).
 *
 * Format JSON attendu :
 * ```json
 * {
 *   "name": "Mon thème",
 *   "light": { "primary": "#3D5A80", "onPrimary": "#FFFFFF", "surface": "#FFFFFF" },
 *   "dark":  { "primary": "#98C1D9", "onPrimary": "#1B2733", "surface": "#243447" }
 * }
 * ```
 *
 * Contraintes :
 * - **10 rôles Material 3 maximum** par variante (`light` / `dark`) :
 *   `primary`, `onPrimary`, `primaryContainer`, `onPrimaryContainer`,
 *   `secondary`, `tertiary`, `surface`, `onSurface`, `background`, `error` ;
 *   les autres rôles sont ignorés (couleurs issues de la palette built-in).
 * - Couleurs au format hexadécimal `#RRGGBB` ou `#AARRGGBB`.
 * - Champs manquants → la valeur de la palette built-in correspondante est
 *   utilisée à l'application ([toLightScheme] / [toDarkScheme]).
 *
 * Le parsing est défensif : [fromJson] lève [SettingsImportException] (message
 * FR) sur JSON corrompu ou couleur mal formée ; [fromJsonOrNull] renvoie null
 * pour le rendu (repli silencieux sur la palette par défaut).
 */
data class CustomTheme(
    val name: String,
    val light: Colors,
    val dark: Colors,
) {
    /**
     * Rôles M3 renseignés dans le fichier importé. Une couleur absente (null)
     * reste à prendre dans la palette built-in au moment de l'application.
     */
    data class Colors(
        val primary: Color? = null,
        val onPrimary: Color? = null,
        val primaryContainer: Color? = null,
        val onPrimaryContainer: Color? = null,
        val secondary: Color? = null,
        val tertiary: Color? = null,
        val surface: Color? = null,
        val onSurface: Color? = null,
        val background: Color? = null,
        val error: Color? = null,
    )

    /** Applique la variante claire, [fallback] complétant les rôles absents. */
    fun toLightScheme(fallback: ColorScheme): ColorScheme =
        lightColorScheme(
            primary = light.primary ?: fallback.primary,
            onPrimary = light.onPrimary ?: fallback.onPrimary,
            primaryContainer = light.primaryContainer ?: fallback.primaryContainer,
            onPrimaryContainer = light.onPrimaryContainer ?: fallback.onPrimaryContainer,
            secondary = light.secondary ?: fallback.secondary,
            tertiary = light.tertiary ?: fallback.tertiary,
            surface = light.surface ?: fallback.surface,
            onSurface = light.onSurface ?: fallback.onSurface,
            background = light.background ?: fallback.background,
            error = light.error ?: fallback.error,
        )

    /** Applique la variante sombre, [fallback] complétant les rôles absents. */
    fun toDarkScheme(fallback: ColorScheme): ColorScheme =
        darkColorScheme(
            primary = dark.primary ?: fallback.primary,
            onPrimary = dark.onPrimary ?: fallback.onPrimary,
            primaryContainer = dark.primaryContainer ?: fallback.primaryContainer,
            onPrimaryContainer = dark.onPrimaryContainer ?: fallback.onPrimaryContainer,
            secondary = dark.secondary ?: fallback.secondary,
            tertiary = dark.tertiary ?: fallback.tertiary,
            surface = dark.surface ?: fallback.surface,
            onSurface = dark.onSurface ?: fallback.onSurface,
            background = dark.background ?: fallback.background,
            error = dark.error ?: fallback.error,
        )

    companion object {
        /** Rôles M3 acceptés par variante, dans l'ordre du format documenté. */
        private val ROLES =
            listOf(
                "primary",
                "onPrimary",
                "primaryContainer",
                "onPrimaryContainer",
                "secondary",
                "tertiary",
                "surface",
                "onSurface",
                "background",
                "error",
            )

        /**
         * Parse un thème depuis du JSON.
         *
         * @throws [SettingsImportException] si le JSON est corrompu ou si une
         * couleur n'est pas au format `#RRGGBB` / `#AARRGGBB`.
         */
        fun fromJson(json: String): CustomTheme {
            val root =
                try {
                    JSONObject(json)
                } catch (e: JSONException) {
                    throw SettingsImportException("Thème illisible (JSON invalide)", e)
                }
            return CustomTheme(
                name = root.optString("name", "").ifBlank { "Thème importé" },
                light = parseColors(root.optJSONObject("light")),
                dark = parseColors(root.optJSONObject("dark")),
            )
        }

        /** Variante non jetable de [fromJson] pour le rendu : null si invalide. */
        fun fromJsonOrNull(json: String): CustomTheme? =
            try {
                fromJson(json)
            } catch (e: SettingsImportException) {
                null
            }

        private fun parseColors(obj: JSONObject?): Colors {
            if (obj == null) return Colors()
            return Colors(
                primary = parseColor(obj, "primary"),
                onPrimary = parseColor(obj, "onPrimary"),
                primaryContainer = parseColor(obj, "primaryContainer"),
                onPrimaryContainer = parseColor(obj, "onPrimaryContainer"),
                secondary = parseColor(obj, "secondary"),
                tertiary = parseColor(obj, "tertiary"),
                surface = parseColor(obj, "surface"),
                onSurface = parseColor(obj, "onSurface"),
                background = parseColor(obj, "background"),
                error = parseColor(obj, "error"),
            )
        }

        private fun parseColor(
            obj: JSONObject,
            role: String,
        ): Color? {
            if (!obj.has(role) || obj.isNull(role)) return null
            val raw = obj.optString(role, "")
            return parseHexColor(raw)
                ?: throw SettingsImportException(
                    "Couleur invalide pour \"$role\" : \"$raw\" (format attendu : #RRGGBB)",
                )
        }

        /**
         * Parse `#RRGGBB` (RVB) ou `#AARRGGBB` (ARGB, convention Android).
         * Toute autre forme → null.
         */
        internal fun parseHexColor(raw: String): Color? {
            val digits = raw.removePrefix("#")
            if (digits.length !in listOf(6, 8)) return null
            if (!digits.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
            val value = digits.toLong(16)
            return if (digits.length == 6) Color(0xFF000000 or value) else Color(value)
        }
    }
}
