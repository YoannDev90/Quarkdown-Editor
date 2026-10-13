package com.quarkdown.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.preview.PreviewScreen
import com.quarkdown.android.preview.PreviewScrollMemory
import com.quarkdown.android.preview.PreviewViewModel
import com.quarkdown.android.ui.editor.EditorScreen
import com.quarkdown.android.ui.editor.EditorViewModel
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
    val previewState by previewViewModel.state.collectAsStateWithLifecycle()
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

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

    // Scroll de l'éditeur préservé à travers les bascules (état saveable
    // retenu par le holder même quand EditorScreen quitte la composition).
    val editorStateHolder = rememberSaveableStateHolder()
    // Scroll de l'aperçu : hoisté ici pour survivre à la destruction de la WebView.
    val previewScrollMemory = remember { PreviewScrollMemory() }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showPreview) {
            PreviewScreen(
                state = previewState,
                scrollMemory = previewScrollMemory,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            editorStateHolder.SaveableStateProvider(key = "editor") {
                EditorScreen(viewModel = editorViewModel)
            }
        }

        PreviewToggle(
            showPreview = showPreview,
            onToggle = { showPreview = !showPreview },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .zIndex(20f),
        )

        SettingsToggle(
            onOpen = { showSettings = true },
            modifier = Modifier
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
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(30f),
            )
        }
    }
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
