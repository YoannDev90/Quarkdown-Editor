package dev.quarkdown.editor.android.ui.editor.core

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.quarkdown.editor.android.R

/**
 * Barre d'outils de l'éditeur : undo/redo, recherche et vue diff.
 *
 * Placée au-dessus de `LspStatusBar` dans le `topBar` de l'`EditorScreen`
 * (elle ne touche pas à `LspOverlays.kt`).
 *
 * Le bouton Diff suit le contrat agent 6 : [canDiff] est faux tant que
 * `savedText` est null (onglet sans sauvegarde connue), auquel cas il est
 * grisé. Il reste visible en lecture seule : « pas de sauvegarde » et
 * « lecture seule » sont des états distincts (plan 8 §6).
 */
@Composable
fun EditorToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    searchOpen: Boolean,
    canDiff: Boolean = false,
    diffOpen: Boolean = false,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleDiff: () -> Unit = {},
    onGoToLine: () -> Unit = {},
    onCommandPalette: () -> Unit = {},
    canFold: Boolean = false,
    foldActive: Boolean = false,
    onToggleFold: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val undoLabel = stringResource(R.string.action_undo)
    val redoLabel = stringResource(R.string.action_redo)
    val diffLabel = stringResource(R.string.editor_diff_toolbar)
    val goToLineLabel = stringResource(R.string.action_go_to_line)
    val foldLabel = stringResource(if (foldActive) R.string.fold_expand else R.string.fold_collapse)
    val searchLabel = stringResource(R.string.action_search)
    val paletteLabel = stringResource(R.string.palette_title)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Pas d'icônes Undo/Redo dans material-icons-core : glyphes Unicode.
            TextButton(onClick = onUndo, enabled = canUndo) {
                Text(
                    text = "↶",
                    modifier = Modifier.semantics { contentDescription = undoLabel },
                )
            }
            TextButton(onClick = onRedo, enabled = canRedo) {
                Text(
                    text = "↷",
                    modifier = Modifier.semantics { contentDescription = redoLabel },
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = onToggleFold, enabled = canFold) {
                Text(
                    text = "⌄",
                    modifier = Modifier.semantics { contentDescription = foldLabel },
                    style = MaterialTheme.typography.titleMedium,
                    color =
                        if (foldActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = if (canFold) 1f else 0.38f)
                        },
                )
            }
            TextButton(onClick = onToggleDiff, enabled = canDiff) {
                Text(
                    // Même pattern a11y (323a2ea) : glyphes Unicode + description.
                    text = "≠",
                    modifier = Modifier.semantics { contentDescription = diffLabel },
                    color =
                        when {
                            diffOpen -> MaterialTheme.colorScheme.primary
                            canDiff -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                )
            }
            IconButton(onClick = onGoToLine) {
                Text(
                    text = "#",
                    modifier =
                        Modifier.semantics {
                            contentDescription = goToLineLabel
                        },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onCommandPalette) {
                Text(
                    text = "⌘",
                    modifier = Modifier.semantics { contentDescription = paletteLabel },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onToggleSearch) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = searchLabel,
                    tint =
                        if (searchOpen) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }
    }
}
