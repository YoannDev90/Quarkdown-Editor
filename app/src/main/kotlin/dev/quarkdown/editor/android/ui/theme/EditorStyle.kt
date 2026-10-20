package dev.quarkdown.editor.android.ui.theme

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import dev.quarkdown.editor.android.util.SettingsRepository

/**
 * Taille de police du champ de texte de l'éditeur, pilotée par les réglages.
 *
 * Fourni par [QuarkdownTheme] : l'éditeur n'a qu'à lire `LocalEditorFontSize.current`
 * (par ex. dans le `TextStyle` du `BasicTextField`).
 */
val LocalEditorFontSize = staticCompositionLocalOf { SettingsRepository.DEFAULT_FONT_SIZE.sp }

/**
 * Police de l'éditeur : monospace système par défaut, ou une police installée
 * par l'utilisateur (voir le dépôt de polices).
 *
 * Fourni par [QuarkdownTheme] : l'éditeur, la gouttière et les surcouches
 * lisent `LocalEditorFontFamily.current`. Les blocs de code gardent la
 * monospace système (c'est le surlignage qui l'impose).
 */
val LocalEditorFontFamily: ProvidableCompositionLocal<FontFamily> =
    staticCompositionLocalOf { FontFamily.Monospace }

/**
 * Retour à la ligne forcé de l'éditeur (`softWrap` du `BasicTextField`), piloté
 * par les réglages.
 *
 * Fourni par [QuarkdownTheme] : l'éditeur lit `LocalEditorWordWrap.current`.
 */
val LocalEditorWordWrap = staticCompositionLocalOf { true }

/**
 * Fermeture automatique des paires (`()`, `{}`, `[]`, guillemets), pilotée par
 * les réglages.
 *
 * Fourni par [QuarkdownTheme] : l'éditeur lit `LocalEditorAutoClose.current`
 * et conditionne `applyAutoClose` à cette valeur.
 */
val LocalEditorAutoClose = staticCompositionLocalOf { true }

/**
 * Indentation automatique au retour à la ligne, pilotée par les réglages.
 *
 * Fourni par [QuarkdownTheme] : l'éditeur lit `LocalEditorAutoIndent.current`
 * et conditionne `applyAutoIndent` à cette valeur.
 */
val LocalEditorAutoIndent = staticCompositionLocalOf { true }

/**
 * Minimap de l'éditeur (affichage réduit du texte en marge), pilotée par les
 * réglages — désactivée par défaut.
 *
 * Contrat pour l'écran d'éditeur : lire `LocalEditorMinimap.current` et
 * n'écrire que via `SettingsRepository.setMinimap`. Fourni par [QuarkdownTheme].
 */
val LocalEditorMinimap = staticCompositionLocalOf { false }
