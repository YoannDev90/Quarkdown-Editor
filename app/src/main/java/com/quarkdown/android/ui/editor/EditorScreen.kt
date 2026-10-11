package com.quarkdown.android.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.highlight.QuarkdownHighlighter
import com.quarkdown.android.highlight.QuarkdownVisualTransformation
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun EditorScreen(
    viewModel: EditorViewModel = viewModel(),
    lspViewModel: LspViewModel = viewModel(),
) {
    val value by viewModel.value.collectAsStateWithLifecycle()

    val lspReady by lspViewModel.ready.collectAsStateWithLifecycle()
    val diagnostics by lspViewModel.diagnostics.collectAsStateWithLifecycle()
    val completionPopup by lspViewModel.completions.collectAsStateWithLifecycle()
    val hoverPopup by lspViewModel.hover.collectAsStateWithLifecycle()
    val lspNotice by lspViewModel.notice.collectAsStateWithLifecycle()

    val colors = MaterialTheme.colorScheme

    // EXTENSION: coloration tree-sitter (sous-plan 2) en tête du
    // CompositeVisualTransformation, pour que les diagnostics restent prioritaires.
    val context = LocalContext.current
    val highlighter = remember(context) { QuarkdownHighlighter(context.applicationContext) }
    val highlightTransformation: VisualTransformation = remember(highlighter, colors) {
        QuarkdownVisualTransformation(highlighter, colors)
    }
    val textTransformation = remember(diagnostics, highlightTransformation, colors) {
        CompositeVisualTransformation(
            highlightTransformation,
            DiagnosticsVisualTransformation(diagnostics, colors),
        )
    }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var fieldCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val cursorOffset = value.selection.end
    val rootSize = rootCoordinates?.size ?: IntSize.Zero
    val anchorValid = rootCoordinates != null && fieldCoordinates != null

    // Position de l'ancrage des overlays : origine du champ + rectangle du curseur.
    val cursorAnchor: Offset = run {
        val root = rootCoordinates
        val field = fieldCoordinates
        if (root == null || field == null) {
            Offset.Zero
        } else {
            val origin = field.localPositionOf(root, Offset.Zero)
            val cursorRect = layoutResult?.let { result ->
                runCatching { result.getCursorRect(cursorOffset.coerceIn(0, value.text.length)) }.getOrNull()
            }
            if (cursorRect == null) origin else origin + Offset(cursorRect.left, cursorRect.top)
        }
    }

    LaunchedEffect(lspNotice) {
        if (lspNotice != null) {
            delay(4_000)
            lspViewModel.clearNotice()
        }
    }

    Scaffold(
        topBar = {
            LspStatusBar(
                ready = lspReady,
                diagnosticCount = diagnostics.size,
                notice = lspNotice,
                onHover = { lspViewModel.requestHover(value) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { rootCoordinates = it },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .lspLongPress { lspViewModel.requestHover(value) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (value.text.isEmpty()) {
                        Text(
                            text = "Commencez à écrire…",
                            color = colors.onSurface.copy(alpha = 0.38f),
                            modifier = Modifier.matchParentSize(),
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                            ),
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { newValue ->
                            viewModel.onValueChange(newValue)
                            lspViewModel.onValueChanged(newValue)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { fieldCoordinates = it },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = colors.onSurface,
                        ),
                        visualTransformation = textTransformation,
                        onTextLayout = { layoutResult = it },
                        cursorBrush = SolidColor(colors.primary),
                        minLines = 8,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }

            // --- couches LSP -------------------------------------------------

            val popup = completionPopup
            if (popup != null && popup.offset == cursorOffset && anchorValid) {
                val anchor = overlayAnchor(cursorAnchor, rootSize, density, maxHeight = OVERLAY_MAX_HEIGHT)
                Box(
                    modifier = Modifier
                        .offset { IntOffset(anchor.x, anchor.y) }
                        .widthIn(max = 320.dp)
                        .heightIn(max = OVERLAY_MAX_HEIGHT)
                        .zIndex(10f),
                ) {
                    CompletionListPopup(
                        completions = popup.items,
                        onSelected = { item ->
                            val newValue = applyCompletion(value, item)
                            lspViewModel.dismissCompletions()
                            viewModel.onValueChange(newValue)
                            lspViewModel.onValueChanged(newValue)
                        },
                    )
                }
            }

            val hover = hoverPopup
            if (hover != null && hover.offset == cursorOffset && anchorValid) {
                val anchor = overlayAnchor(cursorAnchor, rootSize, density, maxHeight = OVERLAY_MAX_HEIGHT)
                Box(
                    modifier = Modifier
                        .offset { IntOffset(anchor.x, anchor.y) }
                        .widthIn(max = 360.dp)
                        .zIndex(11f),
                ) {
                    HoverCard(content = hover.content, onDismiss = lspViewModel::dismissHover)
                }
            }
        }
    }
}

private val OVERLAY_MAX_HEIGHT = 220.dp

/** Ancre l'overlay sous le curseur, en le maintenant dans la zone visible. */
private fun overlayAnchor(
    cursorAnchor: Offset,
    rootSize: IntSize,
    density: androidx.compose.ui.unit.Density,
    maxHeight: androidx.compose.ui.unit.Dp,
): IntOffset {
    val gap = with(density) { 6.dp.toPx() }
    val maxHeightPx = with(density) { maxHeight.toPx() }
    val maxY = (rootSize.height - maxHeightPx).coerceAtLeast(0f)
    val maxX = (rootSize.width - 1).toFloat().coerceAtLeast(0f)
    val x = cursorAnchor.x.coerceIn(0f, maxX)
    val y = (cursorAnchor.y + gap).coerceIn(0f, maxY)
    return IntOffset(x.roundToInt(), y.roundToInt())
}
