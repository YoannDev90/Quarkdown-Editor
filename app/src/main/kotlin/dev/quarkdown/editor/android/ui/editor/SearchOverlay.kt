package dev.quarkdown.editor.android.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.ui.theme.LocalEditorFontFamily
import dev.quarkdown.editor.editor.SearchController
import dev.quarkdown.editor.editor.SearchState

/**
 * Barre de recherche/remplacement (style VS Code mobile) :
 * requête, précédent/suivant, compteur `3/12`, casse, regex, remplacement
 * courant / global. Recalcule les correspondances à chaque changement de
 * texte ou de requête.
 */
@Composable
fun SearchOverlay(
    controller: SearchController,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onClose: () -> Unit,
    autoFocusReplace: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsStateWithLifecycle()

    LaunchedEffect(value.text, state.query, state.caseSensitive, state.useRegex) {
        controller.find(value.text)
    }

    val queryFocus = remember { FocusRequester() }
    val replaceFocus = remember { FocusRequester() }
    LaunchedEffect(autoFocusReplace) {
        if (autoFocusReplace) replaceFocus.requestFocus() else queryFocus.requestFocus()
    }

    val previousLabel = stringResource(R.string.search_previous)
    val nextLabel = stringResource(R.string.search_next)
    val caseLabel = stringResource(R.string.search_case_sensitive)
    val regexLabel = stringResource(R.string.search_regex)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            SearchFieldRow(
                value = state.query,
                onValueChange = { controller.setQuery(it, value.text) },
                placeholder = stringResource(R.string.action_search),
                focusRequester = queryFocus,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = counterLabel(state),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { controller.previous() },
                            enabled = state.matches.isNotEmpty(),
                        ) {
                            Text(
                                text = "↑",
                                modifier = Modifier.semantics { contentDescription = previousLabel },
                            )
                        }
                        TextButton(
                            onClick = { controller.next() },
                            enabled = state.matches.isNotEmpty(),
                        ) {
                            Text(
                                text = "↓",
                                modifier = Modifier.semantics { contentDescription = nextLabel },
                            )
                        }
                        TextButton(
                            onClick = { controller.setCaseSensitive(!state.caseSensitive, value.text) },
                        ) {
                            Text(
                                text = "Aa",
                                modifier = Modifier.semantics { contentDescription = caseLabel },
                                style = MaterialTheme.typography.labelMedium,
                                color =
                                    if (state.caseSensitive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        TextButton(onClick = { controller.setUseRegex(!state.useRegex, value.text) }) {
                            Text(
                                text = ".*",
                                modifier = Modifier.semantics { contentDescription = regexLabel },
                                style = MaterialTheme.typography.labelMedium,
                                color =
                                    if (state.useRegex) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        IconButton(onClick = onClose) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.search_close),
                            )
                        }
                    }
                },
            )
            SearchFieldRow(
                value = state.replaceText,
                onValueChange = controller::setReplaceText,
                placeholder = stringResource(R.string.search_replace_hint),
                focusRequester = replaceFocus,
                trailing = {
                    Row {
                        TextButton(
                            onClick = { replaceCurrent(controller, value, onValueChange) },
                            enabled = state.matches.isNotEmpty(),
                        ) { Text(stringResource(R.string.action_replace)) }
                        TextButton(
                            onClick = {
                                val updated = controller.replaceAll(value.text)
                                if (updated != value.text) {
                                    // La sélection d'origine n'est plus valide après
                                    // remplacement global : on la clamp sur la nouvelle
                                    // longueur (contrairement à replaceCurrent qui place
                                    // le curseur à la fin du remplacement).
                                    val clamped = value.selection.start.coerceIn(0, updated.length)
                                    onValueChange(TextFieldValue(updated, selection = TextRange(clamped)))
                                }
                            },
                            enabled = state.matches.isNotEmpty(),
                        ) { Text(stringResource(R.string.action_replace_all)) }
                    }
                },
            )
        }
    }
}

/**
 * Remplace la correspondance courante et place le curseur à la fin du
 * remplacement (longueur exacte, y compris `$1` en mode regex).
 */
private fun replaceCurrent(
    controller: SearchController,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
) {
    val start = controller.currentOffset() ?: return
    val length = controller.currentMatchLength()
    val updated = controller.replaceCurrent(value.text)
    if (updated == value.text) return
    val caret = (start + (updated.length - value.text.length) + length).coerceIn(0, updated.length)
    onValueChange(TextFieldValue(updated, selection = TextRange(caret)))
}

private fun counterLabel(state: SearchState): String =
    when {
        state.query.isEmpty() -> ""
        state.matches.isEmpty() -> "0/0"
        else -> "${state.currentIndex + 1}/${state.matches.size}"
    }

/** Champ de recherche simple (fond transparent, monospace) + zone d'actions. */
@Composable
private fun SearchFieldRow(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.weight(1f).padding(vertical = 2.dp)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    style =
                        TextStyle(
                            fontFamily = LocalEditorFontFamily.current,
                            fontSize = 14.sp,
                        ),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle =
                    TextStyle(
                        fontFamily = LocalEditorFontFamily.current,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (focusRequester != null) {
                                Modifier.focusRequester(focusRequester)
                            } else {
                                Modifier
                            },
                        ),
            )
        }
        trailing()
    }
}

/**
 * Surlignage des correspondances de recherche (fond), sans décalage d'offset :
 * à placer en dernière transformation de la `CompositeVisualTransformation`
 * pour prévaloir sur la coloration tree-sitter.
 *
 * Les longueurs viennent de [SearchState.matchLengths] (vraies plages),
 * pas de `query.length` — faux en mode regex (`a+` sur "aaa" = 3, pas 2).
 */
class SearchHighlightTransformation(
    private val matches: List<Int>,
    private val matchLengths: List<Int>,
    private val currentIndex: Int,
    private val colors: ColorScheme,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (matches.isEmpty()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val builder = AnnotatedString.Builder().apply { append(text) }
        val end = text.length
        for ((index, start) in matches.withIndex()) {
            val length = matchLengths.getOrElse(index) { 0 }
            val to = (start + length).coerceAtMost(end)
            if (start >= end || to <= start) continue
            val alpha = if (index == currentIndex) 0.75f else 0.35f
            builder.addStyle(SpanStyle(background = colors.tertiary.copy(alpha = alpha)), start, to)
        }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}
