package com.quarkdown.android.ui.files

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quarkdown.android.ui.editor.EditorViewModel

/**
 * Barre d'actions fichier : Ouvrir (SAF), Enregistrer, Enregistrer sous.
 *
 * - "Ouvrir" lance OpenDocument(tous MIME) -> [EditorViewModel.openFromUri].
 * - "Enregistrer" ecrit sur l'URI courante ([EditorViewModel.saveToUri]).
 *   Desactive en mode demo (currentUri == null).
 * - "Enregistrer sous..." lance CreateDocument("text/plain") -> [EditorViewModel.saveToNewUri].
 *
 * Integration (agent 3) : ajouter DocumentActions(viewModel = viewModel)
 * dans le Row de EditorScreen (topBar), une ligne suffit.
 */
@Composable
fun DocumentActions(
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
) {
    val currentUri by viewModel.currentUri.collectAsStateWithLifecycle()

    val openLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.openFromUri(uri)
        }

    val createLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) viewModel.saveToNewUri(uri)
        }

    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { openLauncher.launch(arrayOf("*/*")) }) {
                Text("Ouvrir")
            }
            TextButton(
                onClick = { viewModel.saveToUri() },
                enabled = currentUri != null,
            ) {
                Text("Enregistrer")
            }
            TextButton(onClick = { createLauncher.launch("document.qd") }) {
                Text("Enregistrer sous...")
            }
        }
    }
}
