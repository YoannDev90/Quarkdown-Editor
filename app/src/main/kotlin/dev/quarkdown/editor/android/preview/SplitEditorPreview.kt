package dev.quarkdown.editor.android.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Disposition éditeur + aperçu côte à côte (paysage) ou empilés (portrait).
 *
 * Composable purement présentationnel : le contenu de l'éditeur et celui de
 * l'aperçu sont fournis en slots, ce qui permet à [dev.quarkdown.editor.android.ui.QuarkdownApp]
 * (ou toute autre UI hôte) de réutiliser [dev.quarkdown.editor.android.preview.PreviewScreen]
 * et l'éditeur sans les coupler ici. Intégré dans `QuarkdownApp.kt` (split
 * paysage, aperçu plein écran en portrait).
 *
 * @param isLandscape oriente la disposition. Détecté par l'hôte (source unique
 *        de vérité côté appelant) : ce composable n'impose aucune détection.
 * @param editorContent slot de la moitié éditeur, modifié par le [Modifier] fourni.
 * @param previewContent slot de la moitié preview, modifié par le [Modifier] fourni.
 *
 * La branche portrait (empilée) sert de fallback pour tout hôte qui appelle
 * avec `isLandscape = false`.
 *
 * Comportement de compilation : en mode split l'aperçu est toujours visible, donc
 * [PreviewViewModel.onVisible] doit rester actif (le debounce issu des réglages
 * s'applique alors naturellement à chaque édition).
 */
@Composable
fun SplitEditorPreview(
    isLandscape: Boolean,
    editorContent: @Composable (Modifier) -> Unit,
    previewContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isLandscape) {
        Row(modifier = modifier.fillMaxSize()) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                editorContent(Modifier.fillMaxSize())
            }
            VerticalDivider(modifier = Modifier.fillMaxHeight())
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                previewContent(Modifier.fillMaxSize())
            }
        }
    } else {
        Column(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                editorContent(Modifier.fillMaxSize())
            }
            HorizontalDivider(modifier = Modifier.fillMaxWidth())
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                previewContent(Modifier.fillMaxSize())
            }
        }
    }
}
