package dev.quarkdown.editor.android.highlight

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.quarkdown.editor.editor.BracketMatcher

/**
 * Surligne la paire de parenthèses, crochets ou accolades autour du curseur.
 *
 * Les offsets ne sont pas modifiés ([OffsetMapping.Identity]) : seuls deux
 * caractères reçoivent un fond coloré.
 */
class BracketMatchTransformation(
    private val cursor: Int,
    private val colors: ColorScheme,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val pair = BracketMatcher.pairAt(text.text, cursor) ?: return TransformedText(text, OffsetMapping.Identity)
        val style = SpanStyle(background = colors.primary.copy(alpha = 0.22f))
        val styled =
            buildAnnotatedString {
                append(text)
                addStyle(style, pair.first, pair.first + 1)
                addStyle(style, pair.second, pair.second + 1)
            }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
