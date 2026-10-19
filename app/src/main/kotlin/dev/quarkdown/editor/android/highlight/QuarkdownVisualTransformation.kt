package dev.quarkdown.editor.android.highlight

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

class QuarkdownVisualTransformation(
    private val highlighter: QuarkdownHighlighter,
    private val colors: ColorScheme,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = highlighter.highlight(text.text, colors)
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
