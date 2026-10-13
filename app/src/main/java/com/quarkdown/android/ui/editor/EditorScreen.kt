package com.quarkdown.android.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.highlight.QuarkdownHighlighter
import com.quarkdown.android.highlight.QuarkdownVisualTransformation
import com.quarkdown.android.ui.editor.core.EditorToolbar
import com.quarkdown.android.ui.editor.core.LineNumbersGutter
import com.quarkdown.android.ui.editor.core.SearchController
import com.quarkdown.android.ui.editor.core.UndoRedoManager
import com.quarkdown.android.ui.editor.core.applyAutoClose
import com.quarkdown.android.ui.editor.core.applyAutoIndent
import com.quarkdown.android.ui.editor.core.computeLineNumbers
import com.quarkdown.android.ui.theme.LocalEditorFontSize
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

    // EXTENSION (plan 3) : cœur de l'éditeur.
    val undoRedo = remember { UndoRedoManager() }
    val canUndo by undoRedo.canUndo.collectAsStateWithLifecycle()
    val canRedo by undoRedo.canRedo.collectAsStateWithLifecycle()
    val searchController = remember { SearchController() }
    val searchState by searchController.state.collectAsStateWithLifecycle()
    var searchOpen by remember { mutableStateOf(false) }

    // Toutes les écritures passent par ici : historique, ViewModel et LSP.
    val commit: (TextFieldValue) -> Unit = { newValue ->
        undoRedo.recordState(newValue)
        viewModel.onValueChange(newValue)
        lspViewModel.onValueChanged(newValue)
    }

    // Synchronise l'historique avec les changements programmés du ViewModel
    // (chargement initial, SAF de l'agent 1, …) — no-op si déjà connu.
    LaunchedEffect(value) { undoRedo.recordState(value) }

    val colors = MaterialTheme.colorScheme

    // EXTENSION: coloration tree-sitter (sous-plan 2) en tête du
    // CompositeVisualTransformation, pour que les diagnostics restent prioritaires.
    val context = LocalContext.current
    val highlighter = remember(context) { QuarkdownHighlighter(context.applicationContext) }
    val highlightTransformation: VisualTransformation = remember(highlighter, colors) {
        QuarkdownVisualTransformation(highlighter, colors)
    }
    // Surlignage de recherche en dernière position : son fond prévaut sur la
    // coloration, sans décaler les offsets (mapping Identity partout).
    val searchTransformation: VisualTransformation = remember(
        searchState.matches,
        searchState.query.length,
        searchState.currentIndex,
        colors,
    ) {
        SearchHighlightTransformation(
            matches = searchState.matches,
            queryLength = searchState.query.length,
            currentIndex = searchState.currentIndex,
            colors = colors,
        )
    }
    val textTransformation = remember(
        diagnostics,
        highlightTransformation,
        searchTransformation,
        colors,
    ) {
        CompositeVisualTransformation(
            highlightTransformation,
            DiagnosticsVisualTransformation(diagnostics, colors),
            searchTransformation,
        )
    }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    // Taille de police pilotée par les réglages (agent 2) ; le champ multiligne
    // de foundation 1.12 wrap toujours (softWrap supprimé de l'API legacy).
    val editorFontSize = LocalEditorFontSize.current
    val editorLineHeight = editorFontSize * 1.45f

    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var fieldCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val lineNumbers = remember(value.text, layoutResult) {
        computeLineNumbers(value.text, layoutResult, softWrap = true)
    }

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
            Column {
                EditorToolbar(
                    canUndo = canUndo,
                    canRedo = canRedo,
                    searchOpen = searchOpen,
                    onUndo = { undoRedo.undo()?.let(commit) },
                    onRedo = { undoRedo.redo()?.let(commit) },
                    onToggleSearch = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchController.clear()
                    },
                )
                if (searchOpen) {
                    // Dans le topBar : le champ de texte ne peut pas être masqué.
                    SearchOverlay(
                        controller = searchController,
                        value = value,
                        onValueChange = commit,
                        onClose = {
                            searchOpen = false
                            searchController.clear()
                        },
                    )
                }
                LspStatusBar(
                    ready = lspReady,
                    diagnosticCount = diagnostics.size,
                    notice = lspNotice,
                    onHover = { lspViewModel.requestHover(value) },
                )
            }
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
                    Row(verticalAlignment = Alignment.Top) {
                        LineNumbersGutter(
                            numbers = lineNumbers,
                            fontSize = editorFontSize,
                            lineHeight = editorLineHeight,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (value.text.isEmpty()) {
                                Text(
                                    text = "Commencez à écrire…",
                                    color = colors.onSurface.copy(alpha = 0.38f),
                                    modifier = Modifier.matchParentSize(),
                                    style = TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = editorFontSize,
                                        lineHeight = editorLineHeight,
                                    ),
                                )
                            }
                            BasicTextField(
                                value = value,
                                onValueChange = { newValue ->
                                    val previous = value
                                    commit(
                                        applyAutoClose(previous, newValue)
                                            ?: applyAutoIndent(previous, newValue)
                                            ?: newValue,
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { fieldCoordinates = it },
                                textStyle = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = editorFontSize,
                                    lineHeight = editorLineHeight,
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
                            commit(newValue)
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
