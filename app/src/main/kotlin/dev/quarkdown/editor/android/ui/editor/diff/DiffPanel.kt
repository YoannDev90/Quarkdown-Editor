package dev.quarkdown.editor.android.ui.editor.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.ui.theme.LocalEditorFontFamily
import dev.quarkdown.editor.diff.DiffLine
import dev.quarkdown.editor.diff.MAX_DIFF_LINES
import dev.quarkdown.editor.diff.diffLines

/**
 * Hauteur maximale du panneau : la fenêtre [Dialog] borne déjà l'affichage,
 * ce plafond évite qu'un document immense n'étire le panneau au-delà de
 * l'écran (la liste reste scrollable en dessous).
 */
private val MAX_PANEL_HEIGHT = 640.dp

/** Colonne du marqueur de ligne (`+` / `-` / espace), alignée sur le texte. */
private val PREFIX_WIDTH = 24.dp

/**
 * Dialogue « vs sauvegarde » : liste unifiée buffer ↔ dernier contenu enregistré.
 *
 * [lines] est le résultat de [diffLines] :
 *  - `null` → document trop grand, message explicite pas de calcul ;
 *  - liste vide → aucun écart, message « aucune différence » ;
 *  - sinon, lignes [DiffLine.Keep] / [DiffLine.Add] / [DiffLine.Remove] rendues
 *    avec un marqueur et un fond de couleur.
 *
 * Fermeture par la croix **et** par le retour système : la fenêtre [Dialog]
 * possède sa propre fenêtre Android, `onDismissRequest` y capte le retour —
 * l'équivalent fonctionnel du `BackHandler` du pattern settings (un
 * `BackHandler` de l'activité ne serait de toute façon jamais atteint derrière
 * une fenêtre de dialogue).
 *
 * Couleurs : ajout = `tertiaryContainer`, suppression = `errorContainer`
 * (dérivés de `MaterialTheme.colorScheme`, présents en clair comme en sombre).
 */
@Composable
fun DiffPanel(
    lines: List<DiffLine>?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val diffDescription = stringResource(R.string.diff_title)
    Dialog(onDismissRequest = onClose) {
        Surface(
            modifier = modifier.fillMaxWidth().heightIn(max = MAX_PANEL_HEIGHT),
            shape = RoundedCornerShape(16.dp),
            color = colors.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = diffDescription },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.diff_vs_saved),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.diff_close),
                        )
                    }
                }
                HorizontalDivider()
                when {
                    lines == null ->
                        Text(
                            text = stringResource(R.string.diff_too_large, MAX_DIFF_LINES),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    else -> {
                        val stats = remember(lines) { diffStats(lines) }
                        if (stats.added == 0 && stats.removed == 0) {
                            Text(
                                text = stringResource(R.string.diff_none),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.diff_stats, stats.removed, stats.added),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                items(lines) { line -> DiffRow(line) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compteurs d'ajouts et de suppressions, en une seule passe. */
private data class DiffStats(
    val added: Int,
    val removed: Int,
)

private fun diffStats(lines: List<DiffLine>): DiffStats {
    var added = 0
    var removed = 0
    for (line in lines) {
        when (line) {
            is DiffLine.Add -> added++
            is DiffLine.Remove -> removed++
            is DiffLine.Keep -> Unit
        }
    }
    return DiffStats(added, removed)
}

/** Une ligne du panneau : marqueur de famille + texte monospace. */
@Composable
private fun DiffRow(line: DiffLine) {
    val colors = MaterialTheme.colorScheme
    val (prefix, container, content) =
        when (line) {
            is DiffLine.Keep -> Triple(" ", Color.Transparent, colors.onSurface.copy(alpha = 0.60f))
            is DiffLine.Add -> Triple("+", colors.tertiaryContainer, colors.onTertiaryContainer)
            is DiffLine.Remove -> Triple("−", colors.errorContainer, colors.onErrorContainer)
        }
    Row(
        modifier = Modifier.fillMaxWidth().background(container),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = prefix,
            modifier = Modifier.width(PREFIX_WIDTH).padding(start = 8.dp),
            color = content.copy(alpha = 0.80f),
            fontFamily = LocalEditorFontFamily.current,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            // Une ligne vide aurait une hauteur nulle : un espace garde le rythme.
            text = line.text.ifEmpty { " " },
            modifier = Modifier.weight(1f).padding(end = 12.dp, bottom = 2.dp),
            color = content,
            fontFamily = LocalEditorFontFamily.current,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
