package dev.quarkdown.editor.android.lsp

import org.eclipse.lsp4j.TextEdit

/** Texte réécrit et nouvelle position du curseur. */
data class FormattingResult(
    val text: String,
    val cursor: Int,
)

/**
 * Applique les [edits] LSP (positions UTF-16, 0-based) à [text] et décale
 * [cursor] pour qu'il reste au même endroit logique. Les édits sont appliqués
 * du plus loin au plus près pour garder les offsets d'origine valides.
 *
 * @return null si aucun édit ne change réellement le texte
 */
fun applyFormattingEdits(
    text: String,
    cursor: Int,
    edits: List<TextEdit>,
): FormattingResult? {
    if (edits.isEmpty()) return null
    val spans =
        edits
            .map { edit ->
                Triple(
                    QdLanguageService.offsetAt(text, edit.range.start.line, edit.range.start.character),
                    QdLanguageService.offsetAt(text, edit.range.end.line, edit.range.end.character),
                    edit.newText,
                )
            }.sortedByDescending { it.first }

    var result = text
    var caret = cursor
    for ((start, end, replacement) in spans) {
        val safeStart = start.coerceIn(0, result.length)
        val safeEnd = end.coerceIn(safeStart, result.length)
        result = result.replaceRange(safeStart, safeEnd, replacement)
        val delta = replacement.length - (safeEnd - safeStart)
        caret =
            when {
                caret >= safeEnd -> caret + delta
                caret > safeStart -> safeStart + replacement.length
                else -> caret
            }
    }
    if (result == text) return null
    return FormattingResult(result, caret.coerceIn(0, result.length))
}
