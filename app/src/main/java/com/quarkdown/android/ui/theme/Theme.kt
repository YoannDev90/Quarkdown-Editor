package com.quarkdown.android.ui.theme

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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quarkdown.android.util.AppSettings
import com.quarkdown.android.util.SettingsRepository

/**
 * Dépôt de préférences partagé, fourni par [QuarkdownTheme].
 * Écrit par `SettingsViewModel`, lu par le thème (couleurs dynamiques) et
 * par les écrans qui ont besoin d'autres clés.
 */
val LocalSettingsRepository = staticCompositionLocalOf<SettingsRepository> {
    error("LocalSettingsRepository non fourni : envelopper l'UI dans QuarkdownTheme")
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF3D5A80),
    onPrimary = Color.White,
    secondary = Color(0xFF98C1D9),
    background = Color(0xFFF7F9FC),
    surface = Color.White,
    onBackground = Color(0xFF1B2733),
    onSurface = Color(0xFF1B2733),
)

private val DarkColors = darkColorScheme(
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
 * Fournit aussi [LocalEditorFontSize] et [LocalEditorWordWrap] aux écrans filles.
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
    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    CompositionLocalProvider(
        LocalSettingsRepository provides settingsRepository,
        LocalEditorFontSize provides settings.editorFontSize.sp,
        LocalEditorWordWrap provides settings.editorWordWrap,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
