package dev.quarkdown.editor.android.ui.editor.core

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.quarkdown.editor.editor.FoldedText

/**
 * Applique le repli de code en dernière position de la chaîne de
 * transformations : le texte déjà stylé est découpé selon les segments de
 * [folded], ce qui préserve la coloration des parties visibles.
 *
 * Le marqueur de repli reçoit [markerStyle] ; les styles cachés disparaissent
 * avec le texte qu'ils couvraient. Le mapping d'offsets est porté par
 * [folded] pour que le curseur et les sélections restent sur le texte source.
 */
class FoldingTransformation(
    private val folded: FoldedText,
    private val markerStyle: SpanStyle,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (!folded.hasCollapsed) return TransformedText(text, OffsetMapping.Identity)
        val builder = AnnotatedString.Builder()
        folded.segments.forEach { segment ->
            if (segment.collapsed) {
                builder.pushStyle(markerStyle)
                builder.append(folded.display.substring(segment.displayStart, segment.displayEnd))
                builder.popStyle()
            } else {
                builder.append(text.subSequence(segment.origStart, segment.origEnd))
            }
        }
        return TransformedText(builder.toAnnotatedString(), FoldingOffsetMapping(folded))
    }
}

private class FoldingOffsetMapping(
    private val folded: FoldedText,
) : OffsetMapping {
    override fun originalToTransformed(offset: Int): Int = folded.originalToTransformed(offset)

    override fun transformedToOriginal(offset: Int): Int = folded.transformedToOriginal(offset)
}
