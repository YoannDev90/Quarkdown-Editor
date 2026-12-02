package dev.quarkdown.editor.android.ui.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.lsp.QdLanguageService
import dev.quarkdown.editor.android.lsp.documentationText
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.InsertReplaceEdit
import org.eclipse.lsp4j.InsertTextFormat
import org.eclipse.lsp4j.SymbolKind
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import kotlin.math.roundToInt

/*
 * Couches LSP de l'éditeur : transformation de diagnostic, popup de complétion,
 * carte de hover, popups de navigation (définition / symboles) et barre d'état.
 * Volontairement isolées de EditorScreen.
 */

/** Compose n'expose pas de soulignement ondulé : soulignement plein teinté par sévérité. */
class DiagnosticsVisualTransformation(
    private val diagnostics: List<Diagnostic>,
    private val colors: ColorScheme,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (diagnostics.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val source = text.text
        val builder = AnnotatedString.Builder().apply { append(text) }
        for (diagnostic in diagnostics) {
            val range = diagnostic.range ?: continue
            val start = QdLanguageService.offsetAt(source, range.start.line, range.start.character)
            val end = QdLanguageService.offsetAt(source, range.end.line, range.end.character)
            if (start >= source.length || end <= start) continue
            builder.addStyle(
                SpanStyle(
                    color = colorFor(diagnostic.severity, colors),
                    textDecoration = TextDecoration.Underline,
                ),
                start,
                end.coerceAtMost(source.length),
            )
        }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }

    companion object {
        private val Warning = Color(0xFFF57C00)
        private val Info = Color(0xFF1E88E5)

        fun colorFor(
            severity: DiagnosticSeverity?,
            colors: ColorScheme,
        ): Color =
            when (severity) {
                DiagnosticSeverity.Error -> colors.error
                DiagnosticSeverity.Warning -> Warning
                DiagnosticSeverity.Information -> Info
                else -> colors.outline
            }
    }
}

/**
 * Enchaîne plusieurs [VisualTransformation] (coloration tree-sitter + diagnostics)
 * en composant leurs [OffsetMapping].
 *
 * // EXTENSION LSP : la coloration tree-sitter (sous-plan 2) se branche en 1er argument.
 */
class CompositeVisualTransformation(
    private val transformations: List<VisualTransformation>,
) : VisualTransformation {
    constructor(vararg transformations: VisualTransformation) : this(transformations.toList())

    override fun filter(text: AnnotatedString): TransformedText {
        var current = text
        var mapping: OffsetMapping = OffsetMapping.Identity
        for (transformation in transformations) {
            val filtered = transformation.filter(current)
            val previous = mapping
            mapping =
                object : OffsetMapping {
                    override fun originalToTransformed(offset: Int): Int =
                        filtered.offsetMapping.originalToTransformed(previous.originalToTransformed(offset))

                    override fun transformedToOriginal(offset: Int): Int =
                        previous.transformedToOriginal(filtered.offsetMapping.transformedToOriginal(offset))
                }
            current = filtered.text
        }
        return TransformedText(current, mapping)
    }
}

/**
 * Long-press détecté même si le champ de texte consomme le geste
 * (`requireUnconsumed = false`), sans bloquer les taps/clics normaux.
 */
fun Modifier.lspLongPress(onLongPress: () -> Unit): Modifier =
    pointerInput(onLongPress) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val downPosition = down.position
            val pointerId = down.id
            val longPressed =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        if ((change.position - downPosition).getDistance() > viewConfiguration.touchSlop) break
                    }
                } == null

            if (longPressed) {
                onLongPress()
                // Empêche le menu de sélection du champ pendant la lecture du hover.
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    event.changes.forEach { it.consume() }
                    if (change == null || !change.pressed) break
                }
            }
        }
    }

@Composable
fun CompletionListPopup(
    completions: List<CompletionItem>,
    onSelected: (CompletionItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 8.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
            items(completions.size) { index ->
                val item = completions[index]
                val documentation = remember(item) { item.documentationText() }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelected(item) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val detail = item.detail
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = " — $detail",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!documentation.isNullOrBlank()) {
                        // Doc serveur en markdown (titres, listes, code…),
                        // rendue comme le hover mais compacte (max 4 lignes).
                        Text(
                            text = buildHoverMarkdown(documentation, MaterialTheme.colorScheme),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (index < completions.lastIndex) HorizontalDivider()
            }
        }
    }
}

@Composable
fun HoverCard(
    content: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.widthIn(max = 360.dp),
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 8.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Docs stdlib longues : défilement interne au lieu d'une troncature.
            Text(
                text = buildHoverMarkdown(content, MaterialTheme.colorScheme),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
            )
            TextButton(onClick = onDismiss) { Text("Fermer") }
        }
    }
}

/*
 * --- Hover markdown ---------------------------------------------------------
 * Le serveur renvoie la doc stdlib en markdown. Plutôt qu'une WebView,
 * un mini-renderer suffit pour la doc de fonctions (gras, italique, code,
 * titres, listes, liens) : léger, synchrone, sans dépendance.
 */

private val INLINE_MARKDOWN =
    Regex("""(`[^`]+`)|(\*\*[^*]+\*\*)|(~~[^~]+~~)|(\*[^*]+\*)|(\[[^\]]+\]\([^)]+\))""")
private val HEADING_MARKDOWN = Regex("""^#{1,6}\s+(.*)$""")
private val LIST_MARKDOWN = Regex("""^\s*(?:[-*+]|\d+\.)\s+(.*)$""")

/** Styles partagés du renderer markdown (pur, testable hors composition). */
private object MarkdownStyles {
    val Code =
        SpanStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            background = Color(0x22808080),
        )
    val Bold = SpanStyle(fontWeight = FontWeight.Bold)
    val Italic = SpanStyle(fontStyle = FontStyle.Italic)
    val Strike = SpanStyle(textDecoration = TextDecoration.LineThrough)
    val Link = SpanStyle(textDecoration = TextDecoration.Underline)
}

/**
 * Met en forme une chaîne markdown légère en [AnnotatedString] :
 * titres `#`, listes `-`/`1.`, blocs ` ``` `, gras `**`, italique `*`,
 * barré `~~`, code inline `` ` ``, liens `[texte](url)` (texte conservé,
 * url ignorée).
 */
internal fun buildHoverMarkdown(
    content: String,
    colors: ColorScheme,
): AnnotatedString {
    val builder = AnnotatedString.Builder()
    var inCodeBlock = false
    content.lineSequence().forEachIndexed { index, rawLine ->
        if (index > 0) builder.append('\n')
        val trimmed = rawLine.trim()
        when {
            trimmed.startsWith("```") -> inCodeBlock = !inCodeBlock
            inCodeBlock -> builder.appendWithStyle(MarkdownStyles.Code, rawLine)
            HEADING_MARKDOWN.matches(rawLine) -> {
                val heading =
                    HEADING_MARKDOWN
                        .find(rawLine)
                        ?.groups
                        ?.get(1)
                        ?.value
                        .orEmpty()
                // Gras + markdown inline imbriqué (ex. `## `.align``).
                val token = builder.pushStyle(MarkdownStyles.Bold)
                builder.appendInlineMarkdown(heading, colors)
                builder.pop(token)
            }
            LIST_MARKDOWN.matches(rawLine) -> {
                val item =
                    LIST_MARKDOWN
                        .find(rawLine)
                        ?.groups
                        ?.get(1)
                        ?.value
                        .orEmpty()
                builder.append("• ")
                builder.appendInlineMarkdown(item, colors)
            }
            else -> builder.appendInlineMarkdown(rawLine, colors)
        }
    }
    return builder.toAnnotatedString()
}

private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    colors: ColorScheme,
) {
    var last = 0
    for (match in INLINE_MARKDOWN.findAll(text)) {
        if (match.range.first > last) append(text.substring(last, match.range.first))
        val token = match.value
        when {
            token.startsWith("`") -> appendWithStyle(MarkdownStyles.Code, token.removeSurrounding("`"))
            token.startsWith("**") -> appendWithStyle(MarkdownStyles.Bold, token.removeSurrounding("**"))
            token.startsWith("~~") -> appendWithStyle(MarkdownStyles.Strike, token.removeSurrounding("~~"))
            token.startsWith("*") -> appendWithStyle(MarkdownStyles.Italic, token.removeSurrounding("*"))
            else -> {
                val label = token.substringAfter('[').substringBefore(']')
                appendWithStyle(MarkdownStyles.Link.copy(color = colors.primary), label)
            }
        }
        last = match.range.last + 1
    }
    if (last < text.length) append(text.substring(last))
}

private fun AnnotatedString.Builder.appendWithStyle(
    style: SpanStyle,
    text: String,
) {
    val token = pushStyle(style)
    append(text)
    pop(token)
}

/**
 * Défile [this] (conteneur vertical de l'éditeur) pour amener l'offset texte
 * [cursorOffset] à l'écran : convertit le rectangle curseur (post-transformation,
 * offsets identiques) en coordonnées viewport via [fieldCoordinates] →
 * [rootCoordinates], puis cible `scroll + y - marginPx`.
 *
 * Les trois paramètres sont des accesseurs, pas des valeurs : relus à chaque
 * passe ils voient la mise en page courante (les anciennes coordonnées sont
 * détachées après un remesure).
 *
 * Deux passes : la première approximation est affinée après remesure.
 */
suspend fun ScrollState.scrollToTextOffset(
    layoutResult: () -> TextLayoutResult?,
    fieldCoordinates: () -> LayoutCoordinates?,
    rootCoordinates: () -> LayoutCoordinates?,
    cursorOffset: Int,
    marginPx: Float,
) {
    repeat(2) { pass ->
        if (pass > 0) withFrameNanos { } // laisse la frame se remesurer
        val result = layoutResult() ?: return@repeat
        // Les coordonnées capturées avant le déplacement sont détachées dès que
        // le champ se remesure ; les relire et vérifier `isAttached` évite le
        // `IllegalArgumentException` de `localPositionOf`.
        val field = fieldCoordinates()?.takeIf { it.isAttached } ?: return@repeat
        val root = rootCoordinates()?.takeIf { it.isAttached } ?: return@repeat
        val offset = cursorOffset.coerceIn(0, result.layoutInput.text.length)
        val cursorRect = runCatching { result.getCursorRect(offset) }.getOrNull() ?: return@repeat
        val cursorInViewport =
            runCatching { field.localPositionOf(root, Offset(cursorRect.left, cursorRect.top)) }
                .getOrNull() ?: return@repeat
        val target = (value + cursorInViewport.y - marginPx).coerceIn(0f, maxValue.toFloat())
        if (kotlin.math.abs(target - value) < 1f) return
        scrollTo(target.roundToInt())
    }
}

/**
 * Barre d'état LSP : état du serveur, compteur de diagnostics, hover manuel,
 * et (optionnels) go-to-definition + liste de symboles.
 *
 * [isSaved] (nullable) affiche un indicateur dirty/saved : `●` rouge si non
 * sauvegardé, `✓` discret si sauvegardé. Null = pas d'indicateur (compat).
 *
 * [onDefinition] et [onSymbols] sont nullables : les boutons correspondants
 * ne s'affichent que si le call site les fournit, ce qui garde compatibles
 * les écrans qui ne les ont pas encore branchés.
 */
@Composable
fun LspStatusBar(
    ready: Boolean,
    diagnosticCount: Int,
    notice: String?,
    onHover: () -> Unit,
    isSaved: Boolean? = null,
    wordCount: Int? = null,
    onDefinition: (() -> Unit)? = null,
    onSymbols: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(if (ready) R.string.lsp_ready else R.string.lsp_connecting),
                style = MaterialTheme.typography.labelSmall,
            )
            if (isSaved != null) {
                Text(
                    text = if (isSaved) "✓" else "●",
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (isSaved) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
            if (diagnosticCount > 0) {
                Text(
                    text = pluralStringResource(R.plurals.lsp_diagnostics, diagnosticCount, diagnosticCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (wordCount != null) {
                Text(
                    text = pluralStringResource(R.plurals.word_count, wordCount, wordCount),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (notice != null) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            TextButton(onClick = onHover, enabled = ready) { Text(stringResource(R.string.lsp_hover)) }
            if (onDefinition != null) {
                TextButton(onClick = onDefinition, enabled = ready) { Text(stringResource(R.string.lsp_definition)) }
            }
            if (onSymbols != null) {
                TextButton(onClick = onSymbols, enabled = ready) { Text(stringResource(R.string.lsp_symbols)) }
            }
        }
    }
}

/**
 * Popup de choix quand le go-to-definition trouve plusieurs cibles.
 * Chaque entrée affiche le libellé précalculé ([DefinitionChoice.label]).
 */
@Composable
fun DefinitionChoicePopup(
    choices: List<DefinitionChoice>,
    onSelected: (DefinitionChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 8.dp,
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column {
                Text(
                    text = stringResource(R.string.lsp_go_to_definition),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                    items(choices.size) { index ->
                        val choice = choices[index]
                        Text(
                            text = choice.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelected(choice) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                        if (index < choices.lastIndex) HorizontalDivider()
                    }
                }
            }
        }
    }
}

/**
 * Popup listant les symboles du document (titres `#` + commandes `.`),
 * pour naviguer en un tap vers la ligne cible.
 */
@Composable
fun SymbolsPopup(
    symbols: List<DocumentSymbol>,
    onSelected: (DocumentSymbol) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 8.dp,
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column {
                Text(
                    text = stringResource(R.string.lsp_symbols),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
                HorizontalDivider()
                if (symbols.isEmpty()) {
                    Text(
                        text = stringResource(R.string.lsp_no_symbols),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(symbols.size) { index ->
                            val symbol = symbols[index]
                            val line =
                                (
                                    symbol.selectionRange?.start?.line
                                        ?: symbol.range?.start?.line ?: 0
                                ) + 1
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelected(symbol) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = symbolIcon(symbol),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = symbol.name.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = stringResource(R.string.lsp_line_short, line),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (index < symbols.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

/** Préfixe par type de symbole : `#` pour un titre, `.` pour une commande. */
private fun symbolIcon(symbol: DocumentSymbol): String = if (symbol.kind == SymbolKind.Function) "." else "#"

/**
 * Applique un [CompletionItem] au texte courant : `textEdit`/`InsertReplaceEdit`
 * si le serveur en fournit un, sinon remplacement du mot avant le curseur.
 *
 * Les placeholders de snippet `${1:def}` sont remplacés par leur texte par défaut,
 * et le premier est sélectionné pour que la saisie le remplace.
 */
fun applyCompletion(
    value: TextFieldValue,
    item: CompletionItem,
): TextFieldValue {
    val text = value.text
    val cursor = value.selection.end.coerceIn(0, text.length)
    val (rawStart, rawEnd) = completionRange(item, text, cursor)
    val start = rawStart.coerceIn(0, text.length)
    val end = rawEnd.coerceIn(start, text.length)
    val insertion = completionInsertion(item)
    val replaced = text.substring(0, start) + insertion.text + text.substring(end)

    val placeholderOffset = insertion.placeholderOffset
    val selection =
        if (placeholderOffset < 0) {
            TextRange(start + insertion.text.length)
        } else {
            val from = start + placeholderOffset
            val to = from + insertion.placeholderLength
            if (from == to) TextRange(from) else TextRange(from, to)
        }
    return TextFieldValue(text = replaced, selection = selection)
}

private fun completionRange(
    item: CompletionItem,
    text: String,
    cursor: Int,
): Pair<Int, Int> {
    val edit: Either<TextEdit, InsertReplaceEdit>? = item.textEdit
    when {
        edit != null && edit.isLeft -> {
            val range = edit.left?.range
            if (range != null) {
                return QdLanguageService.offsetAt(text, range.start.line, range.start.character) to
                    QdLanguageService.offsetAt(text, range.end.line, range.end.character)
            }
        }
        edit != null && edit.isRight -> {
            val range = edit.right?.replace
            if (range != null) {
                return QdLanguageService.offsetAt(text, range.start.line, range.start.character) to
                    QdLanguageService.offsetAt(text, range.end.line, range.end.character)
            }
        }
    }
    return wordRange(text, cursor)
}

private fun wordRange(
    text: String,
    cursor: Int,
): Pair<Int, Int> {
    var start = cursor
    while (start > 0 && text[start - 1].isCompletionWordChar()) start--
    return start to cursor
}

private fun Char.isCompletionWordChar(): Boolean = isLetterOrDigit() || this == '_' || this == '-'

/**
 * Insertion calculée : texte définitif, plus offset/longueur du premier
 * placeholder de snippet à sélectionner (`-1` si aucun).
 */
private data class Insertion(
    val text: String,
    val placeholderOffset: Int = -1,
    val placeholderLength: Int = 0,
)

private fun completionInsertion(item: CompletionItem): Insertion {
    val edit: Either<TextEdit, InsertReplaceEdit>? = item.textEdit
    val raw =
        when {
            edit != null && edit.isLeft -> edit.left?.newText
            edit != null && edit.isRight -> edit.right?.newText
            else -> item.insertText
        } ?: item.label ?: ""

    return if (item.insertTextFormat == InsertTextFormat.Snippet) {
        stripSnippet(raw)
    } else {
        Insertion(raw)
    }
}

private val SNIPPET_PLACEHOLDER = Regex("""\$\{(\d+)(?::([^}]*))?\}|\$(\d+)""")

/**
 * Remplace les placeholders `${1:def}` par leur texte par défaut et retient la
 * position du premier, que l'on sélectionne après insertion pour la saisie.
 */
private fun stripSnippet(text: String): Insertion {
    val out = StringBuilder()
    var placeholderOffset = -1
    var placeholderLength = 0
    var cursor = 0
    for (match in SNIPPET_PLACEHOLDER.findAll(text)) {
        out.append(text, cursor, match.range.first)
        val default = match.groups[2]?.value.orEmpty()
        if (placeholderOffset < 0) {
            placeholderOffset = out.length
            placeholderLength = default.length
        }
        out.append(default)
        cursor = match.range.last + 1
    }
    out.append(text, cursor, text.length)
    return Insertion(out.toString(), placeholderOffset, placeholderLength)
}
