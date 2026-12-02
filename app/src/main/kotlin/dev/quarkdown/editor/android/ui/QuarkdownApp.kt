package dev.quarkdown.editor.android.ui

import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.ui.diagnostics.CrashReportDialog
import dev.quarkdown.editor.android.preview.PreviewScreen
import dev.quarkdown.editor.android.preview.PreviewScrollMemory
import dev.quarkdown.editor.android.preview.PreviewViewModel
import dev.quarkdown.editor.android.preview.SplitEditorPreview
import dev.quarkdown.editor.android.ui.editor.EditorScreen
import dev.quarkdown.editor.android.ui.editor.EditorViewModel
import dev.quarkdown.editor.android.ui.files.RecentsOverlay
import dev.quarkdown.editor.android.ui.files.TreeOverlay
import dev.quarkdown.editor.android.ui.palette.CommandPaletteOverlay
import dev.quarkdown.editor.android.ui.settings.SettingsScreen
import dev.quarkdown.editor.document.DocTab
import dev.quarkdown.editor.editor.PaletteCommand
import dev.quarkdown.editor.editor.headingLineAt
import dev.quarkdown.editor.editor.headingSectionAt

/**
 * Racine de l'application : onglets éditeur + onglets Aperçu, arbre SAF.
 *
 * La preview vit ici sous forme d'**onglet** par document (un second chip dans
 * [TabBar], lié au tab source) plutôt que dans [EditorScreen], dont la top bar
 * est occupée par la barre d'état LSP : ainsi la coloration et les overlays
 * LSP ne sont jamais perturbés par l'ajout de la preview.
 */
@Composable
fun QuarkdownApp() {
    CrashReportDialog()
    val editorViewModel: EditorViewModel = viewModel()
    val previewViewModel: PreviewViewModel = viewModel()

    val text by editorViewModel.text.collectAsStateWithLifecycle()
    val editorValue by editorViewModel.value.collectAsStateWithLifecycle()
    val isSaved by editorViewModel.isSaved.collectAsStateWithLifecycle()
    val isReadOnly by editorViewModel.isReadOnly.collectAsStateWithLifecycle()
    val currentUri by editorViewModel.currentUri.collectAsStateWithLifecycle()
    val lastError by editorViewModel.lastError.collectAsStateWithLifecycle()
    val tabs by editorViewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by editorViewModel.activeTabId.collectAsStateWithLifecycle()
    val persistedTree by editorViewModel.persistedTreeUri.collectAsStateWithLifecycle()
    val regrantRequest by editorViewModel.regrantRequest.collectAsStateWithLifecycle()
    val previewState by previewViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var previewFor by rememberSaveable { mutableStateOf<String?>(null) }
    var previewTabs by rememberSaveable(stateSaver = listSaver({ it }, { it })) {
        mutableStateOf<List<String>>(emptyList())
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showRecents by rememberSaveable { mutableStateOf(false) }
    var showTree by rememberSaveable { mutableStateOf(false) }
    var showPalette by rememberSaveable { mutableStateOf(false) }
    // Aperçu synchronisé : section du curseur (onglet actif) et retour par clic
    // sur un titre rendu. Hors onglet actif, le curseur n'est pas connu.
    val previewText = previewFor?.let { id -> if (id == activeTabId) editorValue.text else editorViewModel.textOf(id) }
    val previewSyncSection =
        previewText?.let { source ->
            previewFor?.takeIf { it == activeTabId }?.let { headingSectionAt(source, editorValue.selection.start) }
        }
    val onPreviewHeadingClick: (Int) -> Unit = { index ->
        previewText?.let { source -> headingLineAt(source, index)?.let(editorViewModel::requestJumpToLine) }
    }
    var treeRoot by rememberSaveable { mutableStateOf<String?>(null) }

    // Les ids d'onglets sont éphémères : après une mort de process le compteur
    // repart à zéro. On élague les aperçus qui ne correspondent à aucun onglet
    // vivant (au démarrage `tabs` est vide, en rotation il est déjà peuplé).
    LaunchedEffect(tabs) {
        val live = tabs.mapTo(HashSet()) { it.id }
        previewTabs = previewTabs.filter { it in live }
        if (previewFor != null && previewFor !in live) previewFor = null
    }

    // Workspace par défaut : le dossier interne (`filesDir/documents`, peuplé
    // des assets `demo/`) est inaccessible au sélecteur SAF, il est ouvert en
    // racine `file://` ici. La racine n'est fixée qu'après la restauration de
    // l'arbre SAF mémorisé : « Dossier… » / « Parcourir… » prime s'il existe,
    // sinon l'arbre du workspace s'affiche au démarrage.
    val workspaceRoot =
        remember(editorViewModel.documentFile) {
            editorViewModel.documentFile
                .parentFile
                ?.let {
                    android.net.Uri
                        .fromFile(it)
                        .toString()
                }
        }
    val treeRestored by editorViewModel.treeRestored.collectAsStateWithLifecycle()
    LaunchedEffect(treeRestored, persistedTree, workspaceRoot) {
        if (!treeRestored || treeRoot != null) return@LaunchedEffect
        treeRoot = persistedTree ?: workspaceRoot
        if (treeRoot != null) showTree = true
    }

    // Launchers SAF : ouvrir un fichier, un dossier (arbre), enregistrer le
    // buffer sous un nouveau fichier (« Enregistrer sous… »).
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
    val treeLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                editorViewModel.persistTree(uri)
                treeRoot = uri.toString()
                showTree = true
            }
        }
    val regrantLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            val picked = result.data?.data
            if (picked != null) {
                editorViewModel.onRegrantPicked(picked)
            } else {
                editorViewModel.consumeRegrantRequest()
            }
        }

    val regrantMessage = stringResource(R.string.error_regrant_access)
    val regrantAction = stringResource(R.string.action_regrant)

    // Erreurs transitoires (fichier illisible, permission révoquée…) en
    // Snackbar : le message est effacé du VM dès sa capture pour ne pas
    // se réafficher à la prochaine recomposition.
    LaunchedEffect(lastError) {
        val message = lastError ?: return@LaunchedEffect
        editorViewModel.consumeLastError()
        // Le message de re-grant est porté par la snackbar dédiée ci-dessous,
        // qui offre l'action « Redonner » : pas de doublon.
        if (regrantRequest == null) snackbarHostState.showSnackbar(message)
    }

    // Grant SAF révoqué pendant une écriture : snackbar persistante avec
    // action « Redonner » qui rouvre le sélecteur sur la même URI
    // (ACTION_OPEN_DOCUMENT seul sait prendre EXTRA_INITIAL_URI, le contrat
    // OpenDocument ne le supporte pas). Annulation = on reste sur le brouillon.
    LaunchedEffect(regrantRequest) {
        val target = regrantRequest ?: return@LaunchedEffect
        val result =
            snackbarHostState.showSnackbar(
                message = regrantMessage,
                actionLabel = regrantAction,
                duration = SnackbarDuration.Long,
            )
        if (result == SnackbarResult.ActionPerformed) {
            val intent =
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, target.toUri())
                }
            regrantLauncher.launch(intent)
        } else {
            editorViewModel.consumeRegrantRequest()
        }
    }

    // Un onglet Aperçu est lié au document dont il rend le texte : [previewFor]
    // est l'onglet source affiché, [previewTabs] les documents ayant un onglet
    // Aperçu ouvert. Un onglet source disparu (fermé) rend la vue nulle.
    val previewSource = previewFor?.takeIf { id -> tabs.any { it.id == id } }
    val showPreview = previewSource != null

    // Ouvre (ou active) l'onglet Aperçu du document [docId] : le tab source
    // devient l'onglet actif du VM, condition pour que `text`/LSP/autosave
    // portent sur son buffer pendant l'affichage de l'aperçu.
    fun openPreviewFor(docId: String?) {
        if (docId == null) return
        if (docId !in previewTabs) previewTabs = previewTabs + docId
        if (activeTabId != docId) editorViewModel.switchTab(docId)
        previewFor = docId
    }

    val paletteCommands =
        listOf(
            PaletteCommand("new_tab", stringResource(R.string.palette_new_tab), "new tab onglet fichier créer"),
            PaletteCommand("save", stringResource(R.string.palette_save), "save enregistrer sauvegarder fichier"),
            PaletteCommand(
                "preview",
                stringResource(R.string.palette_toggle_preview),
                "preview aperçu rendu basculer",
            ),
            PaletteCommand("settings", stringResource(R.string.palette_settings), "settings réglages préférences"),
            PaletteCommand("recents", stringResource(R.string.palette_recents), "recents récents historique"),
            PaletteCommand("tree", stringResource(R.string.palette_tree), "tree explorateur fichiers arbre"),
            PaletteCommand(
                "search_files",
                stringResource(R.string.palette_search_files),
                "search recherche fichiers chercher",
            ),
            PaletteCommand("close_tab", stringResource(R.string.palette_close_tab), "close fermer onglet tab"),
        )

    val runPaletteCommand: (PaletteCommand) -> Unit = { command ->
        showPalette = false
        when (command.id) {
            "new_tab" -> editorViewModel.newTab()
            "save" -> editorViewModel.saveNow()
            "preview" -> if (showPreview) previewFor = null else openPreviewFor(activeTabId)
            "settings" -> showSettings = true
            "recents" -> showRecents = true
            "tree", "search_files" -> showTree = true
            "close_tab" ->
                activeTabId?.let { id ->
                    editorViewModel.closeTab(id)
                    if (previewFor == id) previewFor = null
                    previewTabs = previewTabs - id
                }
        }
    }

    // Reprise / abandon de la compilation selon l'onglet Aperçu affiché
    // (recalcul aussi si l'aperçu change de document source).
    LaunchedEffect(previewSource) {
        if (previewSource == null) {
            previewViewModel.onHidden()
        } else {
            previewViewModel.onVisible(editorViewModel.textOf(previewSource) ?: text)
        }
    }

    // Recompilation debouncee a chaque edition (no-op hors preview visible).
    // La garde activeTabId == previewSource évite de recompiler avec le texte
    // d'un autre onglet pendant la transition d'une bascule d'onglet.
    LaunchedEffect(text) {
        if (previewSource != null && activeTabId == previewSource) {
            previewViewModel.onTextChanged(text)
        }
    }

    // Ouverture programmatique d'un autre document (arbre, récents, intent)
    // pendant l'aperçu : l'aperçu du document source est refermé.
    LaunchedEffect(activeTabId) {
        if (previewFor != null && activeTabId != previewFor) previewFor = null
    }

    BackHandler(enabled = showPreview) { previewFor = null }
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

    // Fond thématisé + retrait sous la status bar : le contenu (barre fichier,
    // onglets, overlays plein écran) ne passe plus sous la barre d'état. Les
    // paddings safeDrawing/des enfants deviennent des no-ops sur les insets
    // déjà consommés ici (pas de doublon) ; le fond couvre la bande derrière la
    // status bar en thème clair comme sombre (windowBackground est toujours clair).
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            FileActionsRow(
                isSaved = isSaved,
                isReadOnly = isReadOnly,
                hasUri = currentUri != null,
                onSaveAs = { createLauncher.launch("document.qd") },
                onOpenFile = { openLauncher.launch(arrayOf("*/*")) },
                onOpenTree = { treeLauncher.launch(null) },
                onBrowseTree =
                    persistedTree?.let { root ->
                        {
                            treeRoot = root
                            showTree = true
                        }
                    },
                onSave = { editorViewModel.saveToUri() },
                onRecents = { showRecents = true },
                onSettings = { showSettings = true },
            )
            TabBar(
                tabs = tabs,
                activeTabId = activeTabId,
                previewTabs = previewTabs,
                previewFor = previewSource,
                onSelect = { id ->
                    previewFor = null
                    editorViewModel.switchTab(id)
                },
                onPreview = { openPreviewFor(it) },
                onClose = { id ->
                    editorViewModel.closeTab(id)
                    if (previewFor == id) previewFor = null
                    previewTabs = previewTabs - id
                },
                onClosePreview = { id ->
                    previewTabs = previewTabs - id
                    if (previewFor == id) previewFor = null
                },
                onNew = { editorViewModel.newTab() },
            )
            Box(modifier = Modifier.weight(1f)) {
                when {
                    showPreview && landscape ->
                        SplitEditorPreview(
                            isLandscape = landscape,
                            editorContent = { editorModifier ->
                                Box(modifier = editorModifier) {
                                    editorStateHolder.SaveableStateProvider(key = "editor") {
                                        EditorScreen(
                                            viewModel = editorViewModel,
                                            onCommandPalette = { showPalette = true },
                                        )
                                    }
                                }
                            },
                            previewContent = { previewModifier ->
                                PreviewScreen(
                                    state = previewState,
                                    scrollMemory = previewScrollMemory,
                                    modifier = previewModifier,
                                    syncSection = previewSyncSection,
                                    onHeadingClick = onPreviewHeadingClick,
                                )
                            },
                        )

                    showPreview ->
                        PreviewScreen(
                            state = previewState,
                            scrollMemory = previewScrollMemory,
                            modifier = Modifier.fillMaxSize(),
                            syncSection = previewSyncSection,
                            onHeadingClick = onPreviewHeadingClick,
                        )

                    else ->
                        editorStateHolder.SaveableStateProvider(key = "editor") {
                            EditorScreen(
                                viewModel = editorViewModel,
                                onCommandPalette = { showPalette = true },
                            )
                        }
                }
            }
        }

        PreviewToggle(
            showPreview = showPreview,
            onToggle =
                if (showPreview) {
                    { previewFor = null }
                } else {
                    { openPreviewFor(activeTabId) }
                },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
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
                // Ouvrir un récent crée l'onglet du fichier (ou bascule dessus).
                editorViewModel.openFromUri(entry.uri.toUri())
            },
            onDismiss = { showRecents = false },
            modifier = Modifier.zIndex(40f),
        )

        // Retour à la racine de l'arbre : ferme l'overlay (TreeOverlay gère
        // la remontée tant que le fil d'Ariane a plus d'une étape, handler
        // composé après celui-ci et donc prioritaire).
        BackHandler(enabled = showTree) { showTree = false }

        // Arbre plein écran : tap fichier = nouvel onglet, arrière = remontée.
        if (showTree && treeRoot != null) {
            TreeOverlay(
                rootUri = treeRoot.orEmpty(),
                onOpenFile = { uriString ->
                    showTree = false
                    editorViewModel.openFromUri(uriString.toUri())
                },
                onOpenFileAt = { uriString, line ->
                    showTree = false
                    editorViewModel.openFromUri(uriString.toUri(), line)
                },
                onDismiss = { showTree = false },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .zIndex(45f),
            )
        }

        if (showPalette) {
            CommandPaletteOverlay(
                commands = paletteCommands,
                onRun = runPaletteCommand,
                onDismiss = { showPalette = false },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .zIndex(55f),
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
                text = stringResource(if (showPreview) R.string.app_edit else R.string.app_preview),
                style = MaterialTheme.typography.labelLarge,
            )
        },
    )
}

/**
 * Barre d'onglets (plan 6 §2) : bandeau horizontal scrollable entre la barre
 * d'actions fichier et l'éditeur — nom ellipsé, ● dirty, × fermeture, « + »
 * pour un nouvel onglet. Lecture seule de `tabs`/`activeTabId` : toute la
 * logique (plafond, flush, bascule) vit dans `EditorViewModel`.
 *
 * Un document doté d'un onglet Aperçu ouvert ([previewTabs]) reçoit un second
 * onglet juste après lui (icône ▶) : sélectionner l'éditeur quitte l'aperçu,
 * sélectionner l'aperçu rend le document source ([previewFor] = id source).
 */
@Composable
private fun TabBar(
    tabs: List<DocTab>,
    activeTabId: String?,
    previewTabs: List<String>,
    previewFor: String?,
    onSelect: (String) -> Unit,
    onPreview: (String) -> Unit,
    onClose: (String) -> Unit,
    onClosePreview: (String) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val newTabLabel = stringResource(R.string.app_new_tab)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                key(tab.id) {
                    val active = tab.id == activeTabId && previewFor == null
                    Surface(
                        color =
                            if (active) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.widthIn(max = 170.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tab.name,
                                modifier =
                                    Modifier
                                        .clickable { onSelect(tab.id) }
                                        .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!tab.isSaved) {
                                Text(
                                    text = "●",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(end = 2.dp),
                                )
                            }
                            IconButton(
                                onClick = { onClose(tab.id) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.app_close_tab, tab.name),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    // Onglet Aperçu du document, juste après son éditeur.
                    if (tab.id in previewTabs) {
                        val previewActive = previewFor == tab.id
                        Surface(
                            color =
                                if (previewActive) {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            Row(
                                modifier = Modifier.widthIn(max = 170.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .clickable { onPreview(tab.id) }
                                            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = tab.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onClosePreview(tab.id) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.app_close_preview, tab.name),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            TextButton(onClick = onNew) {
                Text(
                    text = "+",
                    modifier = Modifier.semantics { contentDescription = newTabLabel },
                )
            }
        }
    }
}

/**
 * Barre d'actions fichier : Enregistrer sous… / Ouvrir / Enregistrer / Récents.
 * L'indicateur ● affiche un état non sauvegardé (dirty) de l'onglet actif.
 *
 * « Ouvrir » est un menu : « Fichier… » (sélecteur de fichier existant),
 * « Dossier… » (arbre SAF, `OpenDocumentTree`) et « Parcourir… » si un arbre
 * mémorisé conserve encore son grant.
 *
 * « Enregistrer sous… » crée un fichier SAF et y écrit le buffer courant
 * (via `EditorViewModel.saveToNewUri`) : ce n'est pas un document vierge.
 *
 * En lecture seule ([isReadOnly] : grant SAF sans permission d'écriture),
 * « Enregistrer » est grisé et l'état est affiché — « Enregistrer sous… »
 * reste actif : écrire sur une nouvelle URI reste possible.
 *
 * Sans URI courante ([hasUri] = brouillon sans fichier), « Enregistrer » est
 * aussi grisé : `EditorViewModel.saveToUri` y est un no-op.
 *
 * L'icône ⚙ ([onSettings]) ouvre les réglages depuis cette barre, accessible
 * aussi bien depuis l'éditeur que depuis un onglet Aperçu.
 */
@Composable
private fun FileActionsRow(
    isSaved: Boolean,
    isReadOnly: Boolean,
    hasUri: Boolean,
    onSaveAs: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenTree: () -> Unit,
    onBrowseTree: (() -> Unit)?,
    onSave: () -> Unit,
    onRecents: () -> Unit,
    onSettings: () -> Unit,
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
            TextButton(onClick = onSaveAs) { Text(stringResource(R.string.action_save_as)) }
            OpenMenu(
                onOpenFile = onOpenFile,
                onOpenTree = onOpenTree,
                onBrowseTree = onBrowseTree,
            )
            TextButton(
                onClick = onSave,
                enabled = !isReadOnly && hasUri,
            ) { Text(stringResource(R.string.action_save)) }
            Spacer(modifier = Modifier.weight(1f))
            if (isReadOnly) {
                Text(
                    text = stringResource(R.string.app_read_only),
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
            TextButton(onClick = onRecents) { Text(stringResource(R.string.action_recents)) }
            IconButton(onClick = onSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.action_settings),
                )
            }
        }
    }
}

/**
 * Menu « Ouvrir » : fichier existant, dossier (arbre SAF) et reprise de
 * l'arbre mémorisé s'il est toujours granté.
 */
@Composable
private fun OpenMenu(
    onOpenFile: () -> Unit,
    onOpenTree: () -> Unit,
    onBrowseTree: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.action_open)) }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_open_file)) },
                onClick = {
                    expanded = false
                    onOpenFile()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_open_folder)) },
                onClick = {
                    expanded = false
                    onOpenTree()
                },
            )
            if (onBrowseTree != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_browse)) },
                    onClick = {
                        expanded = false
                        onBrowseTree()
                    },
                )
            }
        }
    }
}
