package dev.quarkdown.editor.android.ui.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.files.FileNames
import dev.quarkdown.editor.files.TreeCrumb
import dev.quarkdown.editor.files.TreeEntry

/**
 * Overlay plein écran de navigation dans un arbre SAF.
 *
 * Fil d'Ariane cliquable, répertoires d'abord, tap fichier texte = ouverture
 * d'un onglet via [onOpenFile] (l'onglet est créé — ou basculé — par
 * `EditorViewModel.openFromUri`). Retour : remonte d'un niveau, puis ferme.
 *
 * Les actions de création, renommage et suppression sont déléguées au
 * [TreeViewModel] (fournisseur SAF ou workspace interne) ; les messages
 * d'échec sont affichés dans une snackbar.
 *
 * @param rootUri arbre choisi (« Dossier… » ou « Parcourir… » mémorisé)
 */
@Composable
fun TreeOverlay(
    rootUri: String,
    onOpenFile: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TreeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(rootUri) { viewModel.openRoot(rootUri) }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        viewModel.consumeMessage()
        snackbarHostState.showSnackbar(text)
    }

    val createFileTitle = stringResource(R.string.tree_new_file)
    val createFolderTitle = stringResource(R.string.tree_new_folder)
    val createLabel = stringResource(R.string.tree_create)
    val renameLabel = stringResource(R.string.tree_rename)
    val deleteLabel = stringResource(R.string.tree_delete)

    var creating by remember { mutableStateOf<CreateKind?>(null) }
    var renaming by remember { mutableStateOf<TreeEntry?>(null) }
    var deleting by remember { mutableStateOf<TreeEntry?>(null) }

    BackHandler(enabled = (state?.crumbs?.size ?: 1) > 1) { viewModel.up() }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tree_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NewEntryMenu(
                            onNewFile = { creating = CreateKind.FILE },
                            onNewFolder = { creating = CreateKind.DIRECTORY },
                        )
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                    }
                }

                BreadcrumbBar(
                    crumbs = state?.crumbs.orEmpty(),
                    onCrumb = { viewModel.goToCrumb(it) },
                )

                val current = state
                when {
                    current == null || current.loading ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }

                    current.entries.isEmpty() ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.tree_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                    else ->
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(current.entries, key = { it.uri }) { entry ->
                                TreeEntryRow(
                                    entry = entry,
                                    onClick = {
                                        if (entry.isDirectory) {
                                            viewModel.enter(entry)
                                        } else {
                                            onOpenFile(entry.uri)
                                        }
                                    },
                                    onRename = { renaming = entry },
                                    onDelete = { deleting = entry },
                                )
                            }
                        }
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    creating?.let { kind ->
        NameDialog(
            title = if (kind == CreateKind.FILE) createFileTitle else createFolderTitle,
            confirmLabel = createLabel,
            initial = "",
            onDismiss = { creating = null },
            onConfirm = { name ->
                if (kind == CreateKind.FILE) viewModel.createFile(name) else viewModel.createDirectory(name)
                creating = null
            },
        )
    }

    renaming?.let { entry ->
        NameDialog(
            title = renameLabel,
            confirmLabel = renameLabel,
            initial = entry.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                viewModel.rename(entry, name)
                renaming = null
            },
        )
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(deleteLabel) },
            text = { Text(stringResource(R.string.tree_delete_confirm, entry.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(entry)
                        deleting = null
                    },
                ) { Text(deleteLabel) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/** Type d'entrée créée depuis le menu « Nouveau ». */
private enum class CreateKind { FILE, DIRECTORY }

/** Bouton « + » ouvrant le choix fichier / dossier. */
@Composable
private fun NewEntryMenu(
    onNewFile: () -> Unit,
    onNewFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.tree_new),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.tree_new_file)) },
                onClick = {
                    expanded = false
                    onNewFile()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.tree_new_folder)) },
                onClick = {
                    expanded = false
                    onNewFolder()
                },
            )
        }
    }
}

/** Dialogue de saisie de nom, partagé par la création et le renommage. */
@Composable
private fun NameDialog(
    title: String,
    confirmLabel: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val valid = FileNames.isValid(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = text.isNotEmpty() && !valid,
                label = { Text(stringResource(R.string.tree_name_hint)) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = valid,
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun BreadcrumbBar(
    crumbs: List<TreeCrumb>,
    onCrumb: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (crumbs.isEmpty()) return
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Text(
                    text = "/",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (index == crumbs.lastIndex) {
                Text(
                    text = crumb.name,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                TextButton(onClick = { onCrumb(index) }) {
                    Text(
                        text = crumb.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeEntryRow(
    entry: TreeEntry,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // Aucune icône folder dans material-icons-core : le suffixe suffit.
                text = if (entry.isDirectory) "${entry.name}/" else entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = onRename) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.tree_rename),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.tree_delete),
                )
            }
        }
    }
}
