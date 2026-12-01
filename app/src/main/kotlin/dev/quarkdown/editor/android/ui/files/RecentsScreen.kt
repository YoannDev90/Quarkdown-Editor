package dev.quarkdown.editor.android.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.document.RecentEntry
import java.text.DateFormat
import java.util.Date

/**
 * Liste des fichiers récents. Tap = ouvrir ([onOpen]), long-press = retirer ([onRemove]).
 * La suppression est déléguée au [RecentsViewModel] puis notifiée via [onRemove].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentsList(
    onOpen: (RecentEntry) -> Unit,
    onRemove: (RecentEntry) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RecentsViewModel = viewModel(),
) {
    val recents by viewModel.recents.collectAsStateWithLifecycle()

    if (recents.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.recents_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(modifier = modifier.fillMaxSize()) {
        items(recents, key = { it.uri }) { entry ->
            RecentItem(
                entry = entry,
                onOpen = { onOpen(entry) },
                onRemove = {
                    viewModel.remove(entry)
                    onRemove(entry)
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentItem(
    entry: RecentEntry,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = onRemove),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = dateFormat.format(Date(entry.lastOpened)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider()
}

/**
 * Overlay plein écran affichant la liste des fichiers récents.
 * À appeler depuis `QuarkdownApp` (propriété d'un autre agent) quand il souhaite
 * afficher les récents. [onOpen] est invoqué avec l'entrée choisie ; [onDismiss]
 * ferme l'overlay.
 */
@Composable
fun RecentsOverlay(
    visible: Boolean,
    onOpen: (RecentEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.recents_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
            }
            RecentsList(
                onOpen = {
                    onOpen(it)
                    onDismiss()
                },
                onRemove = { /* géré en interne par RecentsList */ },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
