package dev.quarkdown.editor.android.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.highlight.BracketMatchTransformation
import dev.quarkdown.editor.android.highlight.QuarkdownHighlighter
import dev.quarkdown.editor.android.highlight.QuarkdownVisualTransformation
import dev.quarkdown.editor.android.lsp.applyFormattingEdits
import dev.quarkdown.editor.android.ui.editor.core.EditorMinimap
import dev.quarkdown.editor.android.ui.editor.core.EditorToolbar
import dev.quarkdown.editor.android.ui.editor.core.FoldingTransformation
import dev.quarkdown.editor.android.ui.editor.core.LineNumbersGutter
import dev.quarkdown.editor.android.ui.editor.core.MINIMAP_MIN_HEIGHT
import dev.quarkdown.editor.android.ui.editor.core.MINIMAP_MIN_WIDTH
import dev.quarkdown.editor.android.ui.editor.core.computeLineNumbers
import dev.quarkdown.editor.android.ui.editor.diff.DiffPanel
import dev.quarkdown.editor.android.ui.theme.LocalEditorAutoClose
import dev.quarkdown.editor.android.ui.theme.LocalEditorAutoIndent
import dev.quarkdown.editor.android.ui.theme.LocalEditorFontFamily
import dev.quarkdown.editor.android.ui.theme.LocalEditorFontSize
import dev.quarkdown.editor.android.ui.theme.LocalEditorMinimap
import dev.quarkdown.editor.android.ui.theme.LocalEditorWordWrap
import dev.quarkdown.editor.android.diagnostics.CrashReporter
import dev.quarkdown.editor.diff.diffLines
import dev.quarkdown.editor.document.applyEditorConfig
import dev.quarkdown.editor.editor.CodeFolding
import dev.quarkdown.editor.editor.FoldedText
import dev.quarkdown.editor.editor.SearchController
import dev.quarkdown.editor.editor.UndoRedoManager
import dev.quarkdown.editor.editor.applyAutoClose
import dev.quarkdown.editor.editor.applyAutoIndent
import dev.quarkdown.editor.editor.applyTabIndent
import dev.quarkdown.editor.editor.countWords
import dev.quarkdown.editor.editor.editorShortcuts
import dev.quarkdown.editor.editor.editorTabShortcut
import dev.quarkdown.editor.editor.lineCount
import dev.quarkdown.editor.editor.lineStartOffset
import dev.quarkdown.editor.editor.singleInsertion
import dev.quarkdown.editor.platform.Logger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    viewModel: EditorViewModel = viewModel(),
    lspViewModel: LspViewModel = viewModel(),
    onCommandPalette: () -> Unit = {},
) {
    val value by viewModel.value.collectAsStateWithLifecycle()
    val isSaved by viewModel.isSaved.collectAsStateWithLifecycle()

    val lspReady by lspViewModel.ready.collectAsStateWithLifecycle()
    val diagnostics by lspViewModel.diagnostics.collectAsStateWithLifecycle()
    val completionPopup by lspViewModel.completions.collectAsStateWithLifecycle()
    val hoverPopup by lspViewModel.hover.collectAsStateWithLifecycle()
    val lspNotice by lspViewModel.notice.collectAsStateWithLifecycle()
    val lspNavigation by lspViewModel.navigation.collectAsStateWithLifecycle()
    val definitionChoices by lspViewModel.definitionChoices.collectAsStateWithLifecycle()
    val lspSymbols by lspViewModel.symbols.collectAsStateWithLifecycle()
    val symbolsVisible by lspViewModel.symbolsVisible.collectAsStateWithLifecycle()
    val fileReference by lspViewModel.fileReference.collectAsStateWithLifecycle()

    // EXTENSION (plan 3) : cœur de l'éditeur.
    val undoRedo = remember { UndoRedoManager() }
    val canUndo by undoRedo.canUndo.collectAsStateWithLifecycle()
    val canRedo by undoRedo.canRedo.collectAsStateWithLifecycle()
    val navigationScope = rememberCoroutineScope()
    val searchController = remember { SearchController() }
    val searchState by searchController.state.collectAsStateWithLifecycle()
    var searchOpen by remember { mutableStateOf(false) }
    var focusReplace by remember { mutableStateOf(false) }
    var goToLineOpen by rememberSaveable { mutableStateOf(false) }
    var pendingJumpOffset by remember { mutableStateOf<Int?>(null) }
    var diffOpen by rememberSaveable { mutableStateOf(false) }

    // CONTRAT agent 6 (plan 6 §6) : `savedText` = base du diff, `editorConfig`
    // = indentation Tab, `loadGeneration` = reset d'undo (plan 8 §4).
    val savedText by viewModel.savedText.collectAsStateWithLifecycle()
    val loadGeneration by viewModel.loadGeneration.collectAsStateWithLifecycle()
    val editorConfig by viewModel.editorConfig.collectAsStateWithLifecycle()

    // Toutes les écritures passent par ici : historique, ViewModel et LSP.
    val commit: (TextFieldValue) -> Unit = { newValue ->
        undoRedo.recordState(newValue)
        viewModel.onValueChange(newValue)
        lspViewModel.onValueChanged(newValue)
        // Entrée : demande les édits d'indentation/espaces au serveur.
        if (singleInsertion(value.text, newValue.text)?.character == '\n') {
            lspViewModel.requestOnTypeFormatting(newValue)
        }
    }

    // Changement de document : réinitialise l'historique pour qu'un Ctrl+Z
    // n'expose pas le contenu du document précédent.
    //
    // Le signal officiel est `loadGeneration` (contrat agent 6) : il couvre le
    // SAF et `newTab()` null→null. On lit la valeur brute du StateFlow, car
    // `activateTab` met `_value` à jour *avant* `_loadGeneration`. S'appuyer sur
    // `LaunchedEffect(value)` ratait le reset quand le nouvel onglet avait le
    // même (texte, sélection) : un StateFlow ne réémet pas une valeur égale, et
    // un Undo avant la première frappe réinjectait l'autre document.
    var lastGeneration by remember { mutableIntStateOf(loadGeneration) }
    LaunchedEffect(loadGeneration) {
        if (loadGeneration != lastGeneration) {
            lastGeneration = loadGeneration
            undoRedo.reset(viewModel.value.value)
        }
    }

    // Synchronise l'historique avec les changements programmés du ViewModel
    // (chargement initial, SAF, …) — no-op si déjà connu.
    LaunchedEffect(value) {
        undoRedo.recordState(value)
    }

    val colors = MaterialTheme.colorScheme

    // Référence de fichier (`.read {…}`) : la « définition » est dans un autre
    // document, on l'ouvre dans un onglet.
    LaunchedEffect(fileReference) {
        val reference = fileReference ?: return@LaunchedEffect
        viewModel.openReferencedFile(reference.path)
        lspViewModel.consumeFileReference()
    }

    // EXTENSION: coloration tree-sitter (sous-plan 2) en tête du
    // CompositeVisualTransformation, pour que les diagnostics restent prioritaires.
    val context = LocalContext.current
    val highlighter = remember(context) { QuarkdownHighlighter(context.applicationContext) }
    val highlightTransformation: VisualTransformation =
        remember(highlighter, colors) {
            QuarkdownVisualTransformation(highlighter, colors)
        }
    // Surlignage de recherche en dernière position : son fond prévaut sur la
    // coloration, sans décaler les offsets (mapping Identity partout).
    val searchTransformation: VisualTransformation =
        remember(
            searchState.matches,
            searchState.matchLengths,
            searchState.currentIndex,
            colors,
        ) {
            SearchHighlightTransformation(
                matches = searchState.matches,
                matchLengths = searchState.matchLengths,
                currentIndex = searchState.currentIndex,
                colors = colors,
            )
        }
    val bracketTransformation: VisualTransformation =
        remember(value.selection.start, colors) {
            BracketMatchTransformation(value.selection.start, colors)
        }

    // Pliage : sections de titres et blocs de code. Les plis sont recalculés à
    // chaque frappe ; un pli dont la plage contient le curseur se rouvre, ce
    // qui rend aussi le marqueur « ⋯ » cliquable (le tap y place le curseur).
    val foldRegions = remember(value.text) { CodeFolding.regions(value.text) }
    var foldedStarts by remember { mutableStateOf<Set<Int>>(emptySet()) }
    LaunchedEffect(loadGeneration) { foldedStarts = emptySet() }
    LaunchedEffect(value.selection.end, foldRegions) {
        val valid = foldRegions.map { it.startLine }.toSet()
        val expanded =
            foldRegions
                .filter { value.selection.end in it.startOffset..it.endOffset }
                .map { it.startLine }
                .toSet()
        val next = (foldedStarts intersect valid) - expanded
        if (next != foldedStarts) foldedStarts = next
    }
    val activeFolds = remember(foldRegions, foldedStarts) { foldRegions.filter { it.startLine in foldedStarts } }
    val foldedText =
        remember(value.text, activeFolds) {
            CodeFolding.folded(
                text = value.text,
                regions = activeFolds,
                foldedStartLines = activeFolds.map { it.startLine }.toSet(),
                marker = "⋯",
            )
        }
    val foldMarkerStyle = SpanStyle(color = colors.primary, background = colors.primary.copy(alpha = 0.12f))
    val foldingTransformation: VisualTransformation =
        remember(foldedText, foldMarkerStyle) { FoldingTransformation(foldedText, foldMarkerStyle) }
    val cursorLine =
        remember(value.text, value.selection.end) {
            value.text.take(value.selection.end.coerceIn(0, value.text.length)).count { it == '\n' }
        }
    val foldTarget = foldRegions.firstOrNull { cursorLine in it.startLine..it.endLine }
    val foldActive = foldTarget != null && foldTarget.startLine in foldedStarts
    val textTransformation =
        remember(
            diagnostics,
            highlightTransformation,
            searchTransformation,
            bracketTransformation,
            foldingTransformation,
            colors,
        ) {
            CompositeVisualTransformation(
                highlightTransformation,
                DiagnosticsVisualTransformation(diagnostics, colors),
                searchTransformation,
                bracketTransformation,
                foldingTransformation,
            )
        }

    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    // Taille de police et retour à la ligne pilotés par les réglages (agent 2).
    // foundation 1.12 wrap toujours (softWrap absent de l'API legacy) : sans
    // retour à la ligne, le champ défile horizontalement au lieu de couper.
    val editorFontSize = LocalEditorFontSize.current
    val editorLineHeight = editorFontSize * 1.45f
    val wordWrap = LocalEditorWordWrap.current
    val autoClose = LocalEditorAutoClose.current
    val autoIndent = LocalEditorAutoIndent.current
    val horizontalScrollState = rememberScrollState()

    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var fieldCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    // Mesure de la largeur non wrappée : en mode sans wrap, le champ reçoit
    // cette largeur explicite au lieu du conteneur, ce qui force le défilement
    // horizontal plutôt que la césure. Approximation : la coloration ne change
    // pas les glyphes, donc la mesure brute du texte suffit.
    val textMeasurer = rememberTextMeasurer()
    val fieldTextStyle =
        TextStyle(
            fontFamily = LocalEditorFontFamily.current,
            fontSize = editorFontSize,
            lineHeight = editorLineHeight,
            color = colors.onSurface,
        )
    var fieldContainerWidth by remember { mutableIntStateOf(0) }
    val measuredUnwrappedPx =
        remember(value.text, fieldTextStyle, wordWrap) {
            // Seuil identique au highlighter : au-delà, la mesure à chaque
            // keystroke coûterait trop cher — on garde la largeur du conteneur.
            if (wordWrap || value.text.length > MAX_MEASURED_LENGTH) {
                0
            } else {
                runCatching {
                    textMeasurer
                        .measure(
                            text = AnnotatedString(value.text),
                            style = fieldTextStyle,
                            constraints = Constraints(maxWidth = Constraints.Infinity),
                        ).size.width
                }.getOrNull() ?: 0
            }
        }
    val unwrappedWidthDp =
        if (wordWrap) {
            0.dp
        } else {
            maxOf(
                with(density) { measuredUnwrappedPx.toDp() },
                with(density) { fieldContainerWidth.toDp() },
            )
        }
    val fieldModifier =
        (
            if (wordWrap) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.width(unwrappedWidthDp).horizontalScroll(horizontalScrollState)
            }
        ).onGloballyPositioned { fieldCoordinates = it }
            .editorShortcuts(
                onUndo = { undoRedo.undo()?.let(commit) },
                onRedo = { undoRedo.redo()?.let(commit) },
                onSave = viewModel::saveNow,
                onFind = {
                    focusReplace = false
                    searchOpen = true
                },
                onReplace = {
                    focusReplace = true
                    searchOpen = true
                },
                onPalette = onCommandPalette,
            )
            // Tab insère l'indentation (`editorConfig` .editorconfig, sinon les
            // défauts du contrat) et est consommé : pas de traversée de focus.
            .editorTabShortcut {
                commit(applyTabIndent(value, editorConfig.useSpaces, editorConfig.indentSize))
            }

    // Défilement vers la correspondance courante quand la recherche est ouverte.
    LaunchedEffect(searchOpen, searchState.currentIndex, searchState.matches, layoutResult) {
        if (!searchOpen) return@LaunchedEffect
        val offset = searchController.currentOffset() ?: return@LaunchedEffect
        val result = layoutResult ?: return@LaunchedEffect
        val field = fieldCoordinates ?: return@LaunchedEffect
        val root = rootCoordinates ?: return@LaunchedEffect
        val rect =
            runCatching { result.getCursorRect(offset.coerceIn(0, value.text.length)) }.getOrNull()
                ?: return@LaunchedEffect
        val fieldTopInContent =
            runCatching { field.localPositionOf(root, Offset.Zero).y }.getOrNull()
                ?: return@LaunchedEffect
        val lineTop = fieldTopInContent + scrollState.value + rect.top
        val lineBottom = lineTop + rect.height
        val margin = with(density) { 64.dp.toPx() }
        val viewport = scrollState.viewportSize.toFloat()
        val current = scrollState.value.toFloat()
        val target =
            when {
                lineTop < current + margin -> (lineTop - margin).coerceAtLeast(0f)
                lineBottom > current + viewport - margin ->
                    (lineBottom - viewport + margin).coerceAtMost(scrollState.maxValue.toFloat())
                else -> current
            }
        if (target != current) scrollState.animateScrollTo(target.roundToInt())
    }

    // « Aller à la ligne » : le texte ne change pas, seule la sélection bouge,
    // donc le layout courant reste valide pour calculer le rectangle cible.
    LaunchedEffect(pendingJumpOffset) {
        val offset = pendingJumpOffset ?: return@LaunchedEffect
        val margin = with(density) { 96.dp.toPx() }
        scrollState.scrollToTextOffset(
            layoutResult = { layoutResult },
            fieldCoordinates = { fieldCoordinates },
            rootCoordinates = { rootCoordinates },
            cursorOffset = offset,
            marginPx = margin,
        )
        pendingJumpOffset = null
    }

    // Édits de formatage à la frappe : appliqués seulement si le texte n'a pas
    // bougé depuis la requête (sinon ils visent une version périmée).
    val pendingFormatting by lspViewModel.formatting.collectAsStateWithLifecycle()
    LaunchedEffect(pendingFormatting) {
        val pending = pendingFormatting ?: return@LaunchedEffect
        lspViewModel.consumeFormatting()
        if (pending.baseText != value.text) return@LaunchedEffect
        applyFormattingEdits(pending.baseText, pending.cursor, pending.edits)?.let { formatted ->
            commit(TextFieldValue(formatted.text, TextRange(formatted.cursor)))
        }
    }

    // Saut demandé de l'extérieur (résultat de recherche multi-fichiers).
    val pendingJumpLine by viewModel.pendingJumpLine.collectAsStateWithLifecycle()
    LaunchedEffect(pendingJumpLine, value.text) {
        val line = pendingJumpLine ?: return@LaunchedEffect
        if (value.text.isEmpty()) return@LaunchedEffect
        viewModel.consumePendingJumpLine()
        lineStartOffset(value.text, line)?.let { offset ->
            commit(TextFieldValue(value.text, TextRange(offset)))
            pendingJumpOffset = offset
        }
    }

    val lineNumbers =
        remember(value.text, foldedText, layoutResult, wordWrap) {
            if (!foldedText.hasCollapsed) {
                computeLineNumbers(value.text, layoutResult, softWrap = wordWrap)
            } else {
                // Les numéros restent ceux du document source : un pli saute
                // des lignes au lieu de renuméroter la suite.
                val displayNumbers = computeLineNumbers(foldedText.display, layoutResult, softWrap = wordWrap)
                mapFoldedLineNumbers(foldedText, displayNumbers)
            }
        }

    val words = remember(value.text) { countWords(value.text) }

    val cursorOffset = value.selection.end
    val rootSize = rootCoordinates?.size ?: IntSize.Zero
    val anchorValid = rootCoordinates != null && fieldCoordinates != null

    // Minimap (plan 8 §1) : réglage agent 7 + seuils de largeur/hauteur du volet
    // (split paysage masqué, plein écran portrait conservé).
    val minimapSetting = LocalEditorMinimap.current
    val minimapVisible =
        minimapSetting &&
            rootSize.width >= with(density) { MINIMAP_MIN_WIDTH.toPx() } &&
            rootSize.height >= with(density) { MINIMAP_MIN_HEIGHT.toPx() }

    // Diff (plan 8 §2) : calcul uniquement à l'ouverture — le panneau est modal,
    // le buffer ne bouge pas pendant. `null` = sans sauvegarde (bouton grisé)
    // ou document trop grand (message dans le panneau).
    val diffLinesResult =
        remember(diffOpen, savedText, value.text, editorConfig) {
            val saved = savedText
            if (!diffOpen || saved == null) {
                null
            } else {
                // Compare ce qui serait écrit : le buffer passe par la même
                // normalisation editorconfig (trim/ligne finale) que la sauvegarde,
                // sinon des espaces de fin non enregistrés apparaissent en écart.
                val buffer = value.text.applyEditorConfig(editorConfig)
                diffLines(saved.split('\n'), buffer.split('\n'))
            }
        }

    // Position de l'ancrage des overlays : origine du champ + rectangle du curseur.
    val cursorAnchor: Offset =
        run {
            val root = rootCoordinates
            val field = fieldCoordinates
            if (root == null || field == null || !root.isAttached || !field.isAttached) {
                Offset.Zero
            } else {
                val origin =
                    runCatching { field.localPositionOf(root, Offset.Zero) }.getOrNull() ?: Offset.Zero
                val cursorRect =
                    layoutResult?.let { result ->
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

    // Navigation LSP (définition / symbole) : applique la valeur cible (texte
    // identique, nouvelle sélection) puis défile le conteneur pour amener le
    // curseur à l'écran — le champ multiligne ne scrolle pas lui-même.
    LaunchedEffect(lspNavigation) {
        val navigation = lspNavigation ?: return@LaunchedEffect
        Logger.d("Navigation", "apply offset=${navigation.selection.end}")
        try {
            commit(navigation)
        } catch (error: Throwable) {
            CrashReporter.record(error, "navigation.commit")
            lspViewModel.clearNavigation()
            return@LaunchedEffect
        }
        // Vidé tout de suite pour qu'un second appui sur le même symbole
        // redéclenche l'effet ; le défilement part hors de cet effet car la clé
        // passerait à null et l'annulerait à sa première suspension.
        lspViewModel.clearNavigation()
        val margin = with(density) { 96.dp.toPx() }
        navigationScope.launch {
            try {
                // Accesseurs : les coordonnées capturées ici seraient détachées
                // dès la remesure du champ provoquée par `commit`.
                scrollState.scrollToTextOffset(
                    layoutResult = { layoutResult },
                    fieldCoordinates = { fieldCoordinates },
                    rootCoordinates = { rootCoordinates },
                    cursorOffset = navigation.selection.end,
                    marginPx = margin,
                )
                Logger.d("Navigation", "scroll done value=${scrollState.value}")
            } catch (error: Throwable) {
                CrashReporter.record(error, "navigation.scroll")
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                EditorToolbar(
                    canUndo = canUndo,
                    canRedo = canRedo,
                    searchOpen = searchOpen,
                    canDiff = savedText != null,
                    diffOpen = diffOpen,
                    onUndo = { undoRedo.undo()?.let(commit) },
                    onRedo = { undoRedo.redo()?.let(commit) },
                    onToggleSearch = {
                        searchOpen = !searchOpen
                        focusReplace = false
                        foldedStarts = emptySet()
                        if (!searchOpen) searchController.clear()
                    },
                    onToggleDiff = { diffOpen = !diffOpen },
                    onGoToLine = {
                        goToLineOpen = true
                        foldedStarts = emptySet()
                    },
                    onCommandPalette = onCommandPalette,
                    canFold = foldTarget != null,
                    foldActive = foldActive,
                    onToggleFold = {
                        val target = foldTarget
                        if (target != null) {
                            if (foldActive) {
                                foldedStarts = foldedStarts - target.startLine
                            } else {
                                foldedStarts = foldedStarts + target.startLine
                                // Sinon le pli se rouvrirait aussitôt : le
                                // curseur est encore dans la plage masquée.
                                val caret = (target.startOffset - 1).coerceAtLeast(0)
                                commit(value.copy(selection = TextRange(caret, caret)))
                            }
                        }
                    },
                )
                if (searchOpen) {
                    // Dans le topBar : le champ de texte ne peut pas être masqué.
                    SearchOverlay(
                        controller = searchController,
                        value = value,
                        onValueChange = commit,
                        autoFocusReplace = focusReplace,
                        onClose = {
                            searchOpen = false
                            focusReplace = false
                            searchController.clear()
                        },
                    )
                }
                LspStatusBar(
                    ready = lspReady,
                    diagnosticCount = diagnostics.size,
                    notice = lspNotice,
                    isSaved = isSaved,
                    wordCount = words,
                    onHover = { lspViewModel.requestHover(value) },
                    onDefinition = { lspViewModel.requestDefinition(value) },
                    onSymbols = lspViewModel::requestSymbols,
                )
            }
        },
    ) { padding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .onGloballyPositioned { rootCoordinates = it },
        ) {
            // Minimap (plan 8 §1) en colonne fixe à droite : elle prend sa place
            // dans le flux (pas d'overlay), d'où les seuils de visibilité.
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(scrollState)
                            .lspLongPress { lspViewModel.requestHover(value) },
                ) {
                    Box(
                        modifier =
                            Modifier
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
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .onSizeChanged { fieldContainerWidth = it.width },
                            ) {
                                if (value.text.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.editor_placeholder),
                                        color = colors.onSurface.copy(alpha = 0.38f),
                                        modifier = Modifier.matchParentSize(),
                                        style =
                                            TextStyle(
                                                fontFamily = LocalEditorFontFamily.current,
                                                fontSize = editorFontSize,
                                                lineHeight = editorLineHeight,
                                            ),
                                    )
                                }
                                BasicTextField(
                                    value = value,
                                    onValueChange = { newValue ->
                                        val previous = value
                                        val withClose =
                                            if (autoClose) applyAutoClose(previous, newValue) else null
                                        val withIndent =
                                            if (autoIndent) applyAutoIndent(previous, newValue) else null
                                        commit(
                                            withClose
                                                ?: withIndent
                                                ?: newValue,
                                        )
                                    },
                                    modifier = fieldModifier,
                                    textStyle = fieldTextStyle,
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
                if (minimapVisible) {
                    EditorMinimap(
                        layoutResult = layoutResult,
                        scrollState = scrollState,
                        fieldCoordinates = fieldCoordinates,
                        rootCoordinates = rootCoordinates,
                    )
                }
            }

            // --- couches LSP -------------------------------------------------

            val popup = completionPopup
            if (popup != null && popup.offset == cursorOffset && anchorValid) {
                val anchor = overlayAnchor(cursorAnchor, rootSize, density, maxHeight = OVERLAY_MAX_HEIGHT)
                Box(
                    modifier =
                        Modifier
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
                    modifier =
                        Modifier
                            .offset { IntOffset(anchor.x, anchor.y) }
                            .widthIn(max = 360.dp)
                            .zIndex(11f),
                ) {
                    HoverCard(content = hover.content, onDismiss = lspViewModel::dismissHover)
                }
            }

            definitionChoices?.let { choices ->
                DefinitionChoicePopup(
                    choices = choices,
                    onSelected = lspViewModel::selectDefinition,
                    onDismiss = lspViewModel::dismissDefinitionChoices,
                )
            }
            if (symbolsVisible) {
                SymbolsPopup(
                    symbols = lspSymbols,
                    onSelected = lspViewModel::navigateToSymbol,
                    onDismiss = lspViewModel::dismissSymbols,
                )
            }
        }
    }

    // Vue diff (plan 8 §2) : panneau modal « vs sauvegarde ». État ouvert
    // saveable (survit à la rotation) ; la fermeture se fait par la croix et
    // par le retour système (la fenêtre Dialog capte `onDismissRequest`).
    if (diffOpen) {
        DiffPanel(
            lines = diffLinesResult,
            onClose = { diffOpen = false },
        )
    }

    if (goToLineOpen) {
        GoToLineDialog(
            maxLine = lineCount(value.text),
            onDismiss = { goToLineOpen = false },
            onConfirm = { line ->
                goToLineOpen = false
                lineStartOffset(value.text, line)?.let { offset ->
                    commit(TextFieldValue(value.text, TextRange(offset)))
                    pendingJumpOffset = offset
                }
            },
        )
    }
}

private val OVERLAY_MAX_HEIGHT = 220.dp

/** Seuil de mesure de la largeur non wrappée (aligné sur le highlighter). */
private const val MAX_MEASURED_LENGTH = 50_000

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

/**
 * Convertit les numéros de ligne du texte replié en numéros du texte source.
 *
 * [displayNumbers] est indexé par ligne visualisée ; null marque une ligne de
 * continuation du word wrap, conservée telle quelle.
 */
private fun mapFoldedLineNumbers(
    folded: FoldedText,
    displayNumbers: List<Int?>,
): List<Int?> {
    val starts = ArrayList<Int>()
    starts += 0
    folded.display.forEachIndexed { index, char -> if (char == '\n') starts += index + 1 }
    return displayNumbers.map { number ->
        number?.let { displayLine ->
            val start = starts.getOrElse(displayLine - 1) { folded.display.length }
            val original = folded.transformedToOriginal(start).coerceIn(0, folded.source.length)
            folded.source.take(original).count { it == '\n' } + 1
        }
    }
}
