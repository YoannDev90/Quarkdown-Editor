package dev.quarkdown.editor.android.ui.editor.core

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quarkdown.editor.android.ui.theme.LocalEditorFontFamily

/**
 * Gutter des numéros de ligne, aligné optiquement avec le champ de l'éditeur.
 *
 * Doit être placé dans le même `Row` que le `BasicTextField` (aligné en haut) :
 * le scroll vertical étant porté par le conteneur parent, le gutter suit le
 * contenu sans synchronisation supplémentaire. Même police
 * ([LocalEditorFontFamily]), même `fontSize`/`lineHeight` que le champ => la
 * première ligne colle exactement.
 *
 * [numbers] est indexé par **ligne visuelle** : `null` = ligne de continuation
 * (word wrap), affichée vide pour conserver l'alignement vertical.
 */
@Composable
fun LineNumbersGutter(
    numbers: List<Int?>,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    lineHeight: TextUnit = 20.sp,
) {
    val content =
        remember(numbers) {
            buildString {
                numbers.forEachIndexed { index, number ->
                    if (index > 0) append('\n')
                    if (number != null) append(number)
                }
            }
        }
    if (numbers.isEmpty()) return
    Text(
        text = content,
        modifier = modifier.padding(end = 2.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        fontFamily = LocalEditorFontFamily.current,
        fontSize = fontSize,
        lineHeight = lineHeight,
        textAlign = TextAlign.End,
    )
}

/**
 * Mappe les lignes logiques du texte à leur numéro, indexé par ligne visuelle.
 *
 * Sans wrap (ou sans [TextLayoutResult] disponible), chaque ligne logique est
 * une ligne visuelle. Avec le wrap, les lignes de continuation reçoivent
 * `null` et le numéro saute à la première ligne visuelle de chaque ligne
 * logique, via [TextLayoutResult.getLineForOffset].
 */
fun computeLineNumbers(
    text: String,
    layoutResult: TextLayoutResult?,
    softWrap: Boolean,
): List<Int?> {
    val logicalCount = text.count { it == '\n' } + 1
    val result = layoutResult
    val visualCount = result?.lineCount ?: 0
    if (!softWrap || result == null || visualCount <= 0 || visualCount == logicalCount) {
        return List(logicalCount) { it + 1 }
    }

    val numbers = arrayOfNulls<Int>(visualCount)
    var lineStart = 0
    for (logical in 1..logicalCount) {
        val offset = lineStart.coerceIn(0, text.length)
        val visual =
            runCatching { result.getLineForOffset(offset) }
                .getOrNull()
                ?.coerceIn(0, visualCount - 1)
        if (visual != null) numbers[visual] = logical
        val newline = text.indexOf('\n', lineStart)
        lineStart = if (newline < 0) text.length else newline + 1
    }
    return numbers.toList()
}
