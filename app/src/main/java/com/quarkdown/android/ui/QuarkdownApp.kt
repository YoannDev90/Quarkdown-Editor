package com.quarkdown.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.preview.PreviewScreen
import com.quarkdown.android.preview.PreviewViewModel
import com.quarkdown.android.ui.editor.EditorScreen
import com.quarkdown.android.ui.editor.EditorViewModel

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

    Box(modifier = Modifier.fillMaxSize()) {
        if (showPreview) {
            PreviewScreen(
                state = previewState,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            EditorScreen(viewModel = editorViewModel)
        }

        PreviewToggle(
            showPreview = showPreview,
            onToggle = { showPreview = !showPreview },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .zIndex(20f),
        )
    }
}

@Composable
private fun PreviewToggle(
    showPreview: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onToggle,
        modifier = modifier
            .shadow(elevation = 6.dp, shape = MaterialTheme.shapes.large)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.primaryContainer),
    ) {
        Text(
            text = if (showPreview) "Éditer" else "Aperçu",
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
