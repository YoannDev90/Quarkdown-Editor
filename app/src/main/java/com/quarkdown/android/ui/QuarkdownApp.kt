package com.quarkdown.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.preview.PreviewScreen
import com.quarkdown.android.preview.PreviewScrollMemory
import com.quarkdown.android.preview.PreviewViewModel
import com.quarkdown.android.preview.SplitEditorPreview
import com.quarkdown.android.ui.editor.EditorScreen
import com.quarkdown.android.ui.editor.EditorViewModel
import com.quarkdown.android.ui.files.RecentsOverlay
import com.quarkdown.android.ui.settings.SettingsScreen

/**
 * Racine de l'application : bascule éditeur <-> preview.
 *
 * Le basculement vit ici plutôt que dans [EditorScreen], dont la top bar est
 * occupée par la barre d'état LSP : ainsi la coloration et les overlays LSP
 * ne sont jamais perturbés par l'ajout de la preview.
 */
@Composable
fun QuarkdownApp() {
    val editorViewModel: EditorViewModel = viewModel()
    val previewViewModel: PreviewViewModel = viewModel()

    val text by editorViewModel.text.collectAsStateWithLifecycle()
    val isSaved by editorViewModel.isSaved.collectAsStateWithLifecycle()
    val isReadOnly by editorViewModel.isReadOnly.collectAsStateWithLifecycle()
    val currentUri by editorViewModel.currentUri.collectAsStateWithLifecycle()
    val pendingUri by editorViewModel.pendingUri.collectAsStateWithLifecycle()
    val lastError by editorViewModel.lastError.collectAsStateWithLifecycle()
    val previewState by previewViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showRecents by rememberSaveable { mutableStateOf(false) }

    // Erreurs transitoires (fichier illisible, permission révoquée…) en
    // Snackbar : le message est effacé du VM dès sa capture pour ne pas
    // se réafficher à la prochaine recomposition.
    LaunchedEffect(lastError) {
        val message = lastError ?: return@LaunchedEffect
        editorViewModel.consumeLastError()
        snackbarHostState.showSnackbar(message)
    }

    // Launchers SAF : ouvrir un fichier existant, enregistrer le buffer sous
    // un nouveau fichier (« Enregistrer sous… », pas un document vierge).
    val openLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) editorViewModel.openFromUri(uri)
        }
    val createLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/plain"),
        ) { uri ->
            if (uri != null) editorViewModel.saveToNewUri(uri)
        }

    // Reprise / abandon de la compilation selon la visibilité de l'aperçu.
    LaunchedEffect(showPreview) {
        if (showPreview) {
            previewViewModel.onVisible(text)
        } else {
            previewViewModel.onHidden()
        }
    }

    // Recompilation debouncee a chaque edition (no-op hors preview visible).
    LaunchedEffect(text) {
        if (showPreview) previewViewModel.onTextChanged(text)
    }

    BackHandler(enabled = showPreview) { showPreview = false }
    // Composé après le précédent : en priorité, le retour ferme les réglages.
    BackHandler(enabled = showSettings) { showSettings = false }
    // Composé en dernier : Compose donne la priorité au dernier handler actif,
    // donc le retour ferme d'abord l'overlay récents, jamais les réglages ou
    // la preview restant derrière.
    BackHandler(enabled = showRecents) { showRecents = false }

    // Scroll de l'éditeur préservé à travers les bascules (état saveable
    // retenu par le holder même quand EditorScreen quitte la composition).
    val editorStateHolder = rememberSaveableStateHolder()
    // Scroll de l'aperçu : hoisté ici pour survivre à la destruction de la WebView.
    val previewScrollMemory = remember { PreviewScrollMemory() }

    // En paysage, l'aperçu s'affiche en split view aux côtés de l'éditeur ;
    // en portrait, il garde l'écran entier. L'aperçu restant visible dans les
    // deux cas, le debounce de compilation existant s'applique sans changement.
    val containerSize = LocalWindowInfo.current.containerSize
    val landscape = containerSize.width > containerSize.height

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            FileActionsRow(
                isSaved = isSaved,
                isReadOnly = isReadOnly,
                hasUri = currentUri != null,
                onSaveAs = { createLauncher.launch("document.qd") },
                onOpen = { openLauncher.launch(arrayOf("*/*")) },
                onSave = { editorViewModel.saveToUri() },
                onRecents = { showRecents = true },
            )
            Box(modifier = Modifier.weight(1f)) {
                when {
                    showPreview && landscape ->
                        SplitEditorPreview(
                            isLandscape = landscape,
                            editorContent = { editorModifier ->
                                Box(modifier = editorModifier) {
                                    editorStateHolder.SaveableStateProvider(key = "editor") {
                                        EditorScreen(viewModel = editorViewModel)
                                    }
                                }
                            },
                            previewContent = { previewModifier ->
                                PreviewScreen(
                                    state = previewState,
                                    scrollMemory = previewScrollMemory,
                                    modifier = previewModifier,
                                )
                            },
                        )

                    showPreview ->
                        PreviewScreen(
                            state = previewState,
                            scrollMemory = previewScrollMemory,
                            modifier = Modifier.fillMaxSize(),
                        )

                    else ->
                        editorStateHolder.SaveableStateProvider(key = "editor") {
                            EditorScreen(viewModel = editorViewModel)
                        }
                }
            }
        }

        PreviewToggle(
            showPreview = showPreview,
            onToggle = { showPreview = !showPreview },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .zIndex(20f),
        )

        SettingsToggle(
            onOpen = { showSettings = true },
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .zIndex(20f),
        )

        // Au-dessus de l'éditeur et de la preview, sans les démonter (scroll,
        // état LSP et WebView préservés pendant l'édition des réglages).
        if (showSettings) {
            SettingsScreen(
                onBack = { showSettings = false },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .zIndex(30f),
            )
        }

        RecentsOverlay(
            visible = showRecents,
            onOpen = { entry ->
                showRecents = false
                editorViewModel.openFromUri(entry.uri.toUri())
            },
            onDismiss = { showRecents = false },
            modifier = Modifier.zIndex(40f),
        )

        // Ouverture d'une URI différente alors que le buffer est dirty :
        // le VM met l'ouverture en attente, l'utilisateur tranche ici.
        if (pendingUri != null) {
            PendingChangesDialog(
                onConfirm = { editorViewModel.confirmPendingOpen() },
                onDismiss = { editorViewModel.cancelPendingOpen() },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .zIndex(50f),
        )
    }
}

/**
 * Dialogue « Modifications non enregistrées » affiché quand ouvrir un autre
 * fichier écraserait le buffer courant (non sauvegardé).
 * Confirmer charge l'URI en attente ([EditorViewModel.confirmPendingOpen]),
 * annuler préserve les modifications ([EditorViewModel.cancelPendingOpen]).
 */
@Composable
private fun PendingChangesDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifications non enregistrées") },
        text = {
            Text("Le document contient des modifications non enregistrées. Voulez-vous les abandonner pour ouvrir le fichier demandé ?")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Ouvrir quand même") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun PreviewToggle(
    showPreview: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExtendedFloatingActionButton(
        onClick = onToggle,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        icon = {
            Icon(
                imageVector = if (showPreview) Icons.Default.Edit else Icons.Default.PlayArrow,
                contentDescription = null,
            )
        },
        text = {
            Text(
                text = if (showPreview) "Éditer" else "Aperçu",
                style = MaterialTheme.typography.labelLarge,
            )
        },
    )
}

@Composable
private fun SettingsToggle(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SmallFloatingActionButton(
        onClick = onOpen,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = "Réglages",
        )
    }
}

/**
 * Barre d'actions fichier : Enregistrer sous… / Ouvrir / Enregistrer / Récents.
 * L'indicateur ● affiche un état non sauvegardé (dirty).
 *
 * « Enregistrer sous… » crée un fichier SAF et y écrit le buffer courant
 * (via `EditorViewModel.saveToNewUri`) : ce n'est pas un document vierge.
 *
 * En lecture seule ([isReadOnly] : grant SAF sans permission d'écriture),
 * « Enregistrer » est grisé et l'état est affiché — « Enregistrer sous… »
 * reste actif : écrire sur une nouvelle URI reste possible.
 *
 * Sans URI courante ([hasUri] = mode démo), « Enregistrer » est aussi grisé :
 * `EditorViewModel.saveToUri` y est un no-op (le fichier démo est tenu par
 * l'autosave, pas par la sauvegarde manuelle).
 */
@Composable
private fun FileActionsRow(
    isSaved: Boolean,
    isReadOnly: Boolean,
    hasUri: Boolean,
    onSaveAs: () -> Unit,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onRecents: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onSaveAs) { Text("Enregistrer sous…") }
            TextButton(onClick = onOpen) { Text("Ouvrir") }
            TextButton(
                onClick = onSave,
                enabled = !isReadOnly && hasUri,
            ) { Text("Enregistrer") }
            Spacer(modifier = Modifier.weight(1f))
            if (isReadOnly) {
                Text(
                    text = "Lecture seule",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            if (!isSaved) {
                Text(
                    text = "●",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            TextButton(onClick = onRecents) { Text("Récents") }
        }
    }
}
