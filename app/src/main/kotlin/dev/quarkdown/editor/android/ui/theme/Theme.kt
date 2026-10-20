package dev.quarkdown.editor.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quarkdown.editor.android.font.FontRepository
import dev.quarkdown.editor.android.util.SettingsRepository
import dev.quarkdown.editor.settings.AppSettings

private val LightColors =
    lightColorScheme(
        primary = Color(0xFF3D5A80),
        onPrimary = Color.White,
        secondary = Color(0xFF98C1D9),
        background = Color(0xFFF7F9FC),
        surface = Color.White,
        onBackground = Color(0xFF1B2733),
        onSurface = Color(0xFF1B2733),
    )

private val DarkColors =
    darkColorScheme(
        primary = Color(0xFF98C1D9),
        onPrimary = Color(0xFF1B2733),
        secondary = Color(0xFF3D5A80),
        background = Color(0xFF1B2733),
        surface = Color(0xFF243447),
        onBackground = Color(0xFFE0E6ED),
        onSurface = Color(0xFFE0E6ED),
    )

/**
 * Thème de l'application.
 *
 * Les couleurs dynamiques (Material You) suivent le réglage `dynamicColor` de
 * [SettingsRepository] : sur Android 12+ elles sont donc éditables depuis l'écran
 * Réglages. Passer un [dynamicColor] explicite contourne le réglage.
 *
 * Preset `custom` : si l'utilisateur a importé un thème ([CustomTheme]),
 * ses couleurs remplacent les palettes intégrées (variante claire/sombre selon
 * le mode système). **`useDynamicColor` est ignoré en preset custom** — le JSON
 * importé prime sur Material You ; un thème corrompu retombe silencieusement
 * sur les palettes par défaut.
 *
 * Fournit aussi [LocalEditorFontSize], [LocalEditorWordWrap],
 * [LocalEditorAutoClose], [LocalEditorAutoIndent] et [LocalEditorMinimap]
 * aux écrans filles.
 */
@Composable
fun QuarkdownTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val settingsRepository = remember(context) { SettingsRepository.getInstance(context) }
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
        lifecycle = LocalLifecycleOwner.current.lifecycle,
    )

    val useDynamicColor = dynamicColor ?: settings.useDynamicColor

    // Police de l'éditeur : police installée si elle existe encore, sinon la
    // monospace système (police supprimée entre-temps).
    val fontRepository = remember(context) { FontRepository(context) }
    val editorFontFamily =
        remember(settings.editorFontId, fontRepository) {
            fontRepository
                .find(settings.editorFontId)
                ?.let { fontRepository.fontFamily(it) }
                ?: FontFamily.Monospace
        }
    val colorScheme =
        when {
            settings.themePreset == SettingsRepository.THEME_PRESET_CUSTOM -> {
                val custom =
                    remember(settings.customThemeJson) {
                        settings.customThemeJson?.let(CustomTheme::fromJsonOrNull)
                    }
                when {
                    custom != null && darkTheme -> custom.toDarkScheme(DarkColors)
                    custom != null -> custom.toLightScheme(LightColors)
                    useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                    }
                    darkTheme -> DarkColors
                    else -> LightColors
                }
            }
            useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> DarkColors
            else -> LightColors
        }

    CompositionLocalProvider(
        LocalEditorFontSize provides settings.editorFontSize.sp,
        LocalEditorFontFamily provides editorFontFamily,
        LocalEditorWordWrap provides settings.editorWordWrap,
        LocalEditorAutoClose provides settings.autoCloseBrackets,
        LocalEditorAutoIndent provides settings.autoIndent,
        LocalEditorMinimap provides settings.minimap,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

/**
 * Couleurs d'aperçu (5 rôles) affichées dans la section Thèmes des réglages,
 * pour les variantes claire puis sombre. [custom] null (ou sans rôle renseigné)
 * → palette built-in correspondante.
 */
internal fun themeSwatches(
    custom: CustomTheme?,
    dark: Boolean,
): List<Color> {
    val scheme =
        when {
            custom != null && dark -> custom.toDarkScheme(DarkColors)
            custom != null -> custom.toLightScheme(LightColors)
            dark -> DarkColors
            else -> LightColors
        }
    return listOf(scheme.primary, scheme.secondary, scheme.surface, scheme.background, scheme.error)
}
