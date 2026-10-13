package com.quarkdown.android.preview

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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * Disposition éditeur + aperçu côte à côte (paysage) ou empilés (portrait).
 *
 * Composable purement présentationnel : le contenu de l'éditeur et celui de
 * l'aperçu sont fournis en slots, ce qui permet à [com.quarkdown.android.ui.QuarkdownApp]
 * (ou toute autre UI hôte) de réutiliser [com.quarkdown.android.preview.PreviewScreen]
 * et l'éditeur sans les coupler ici.
 *
 * Intégration attendue (hors périmètre Agent 5 — `QuarkdownApp.kt` appartient à
 * l'agent 2) ; l'éditeur ne prend pas encore de `Modifier`, l'adaptateur est à
 * la charge de l'intégrateur :
 * ```kotlin
 * SplitEditorPreview(
 *     editorContent = { Box(it) { EditorScreen() } },
 *     previewContent = { PreviewScreen(state, it, scrollMemory) },
 * )
 * ```
 *
 * Comportement de compilation : en mode split l'aperçu est toujours visible, donc
 * [PreviewViewModel.onVisible] doit rester actif (le debounce de 500 ms existant
 * s'applique alors naturellement à chaque édition).
 */
@Composable
fun SplitEditorPreview(
    editorContent: @Composable (Modifier) -> Unit,
    previewContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp

    if (landscape) {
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
