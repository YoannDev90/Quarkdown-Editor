package com.quarkdown.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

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

@Composable
fun QuarkdownTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
