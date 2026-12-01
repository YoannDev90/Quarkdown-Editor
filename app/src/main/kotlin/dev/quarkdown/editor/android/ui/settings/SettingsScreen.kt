package dev.quarkdown.editor.android.ui.settings

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.quarkdown.editor.android.BuildConfig
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.android.font.FontRepository
import dev.quarkdown.editor.android.ui.theme.CustomTheme
import dev.quarkdown.editor.android.ui.theme.themeSwatches
import dev.quarkdown.editor.android.util.SettingsImportException
import dev.quarkdown.editor.android.util.SettingsRepository
import dev.quarkdown.editor.android.util.SettingsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private val DEBOUNCE_CHOICES = listOf(250L, 500L, 1000L)

/** Nom de fichier suggéré à l'export des réglages (`CreateDocument`). */
private const val EXPORT_SUGGESTED_NAME = "quarkdown-settings.json"

/** Type MIME unique manipulé par l'export/import de réglages et de thèmes. */
private val JSON_MIME = arrayOf("application/json")

/**
 * Types MIME acceptés pour l'import d'une police.
 *
 * `application/octet-stream` est requis : beaucoup de fournisseurs de
 * documents ne déclarent pas de type pour un `.ttf`.
 */
private val FONT_MIME =
    arrayOf(
        "font/ttf",
        "font/otf",
        "application/x-font-ttf",
        "application/x-font-otf",
        "application/font-sfnt",
        "application/octet-stream",
    )

/**
 * Écran des réglages applicatifs : éditeur, preview, apparence, thèmes,
 * sauvegarde, à propos.
 *
 * Les valeurs sont persistées via [SettingsViewModel] (DataStore) et se
 * répercutent immédiatement sur le thème et l'éditeur. L'export/import des
 * réglages et l'import de thème passent par des launchers SAF enregistrés ici
 * même — rien n'est ajouté au shell de l'application.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val exportedMessage = stringResource(R.string.settings_exported)
    val exportFailedMessage = stringResource(R.string.settings_export_failed)
    val readFailedMessage = stringResource(R.string.settings_read_failed)
    val importedMessage = stringResource(R.string.settings_imported)
    val invalidFileMessage = stringResource(R.string.settings_invalid_file)
    val themeImportedMessage = stringResource(R.string.settings_theme_imported)
    val themeInvalidMessage = stringResource(R.string.settings_theme_invalid)
    val fontInstalledMessage = stringResource(R.string.settings_font_installed)
    val fontInstallFailedMessage = stringResource(R.string.settings_font_install_failed)

    // Export : CreateDocument suggère le nom, on écrit le JSON via ContentResolver.
    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val success =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val json = viewModel.exportSettingsJson()
                            val stream =
                                context.contentResolver.openOutputStream(uri)
                                    ?: error("Flux d'écriture indisponible")
                            stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        }.isSuccess
                    }
                snackbarHostState.showSnackbar(
                    if (success) {
                        exportedMessage
                    } else {
                        exportFailedMessage
                    },
                )
            }
        }

    // Import de réglages : OpenDocument (application/json) puis restauration.
    val importSettingsLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val message =
                    try {
                        val json = readTextOrNull(context, uri)
                        if (json == null) {
                            readFailedMessage
                        } else {
                            viewModel.importSettings(json)
                            importedMessage
                        }
                    } catch (_: SettingsImportException) {
                        invalidFileMessage
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        readFailedMessage
                    }
                snackbarHostState.showSnackbar(message)
            }
        }

    // Import de thème custom : même format JSON, autre emplacement de stockage.
    val importThemeLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val message =
                    try {
                        val json = readTextOrNull(context, uri)
                        if (json == null) {
                            readFailedMessage
                        } else {
                            viewModel.importTheme(json)
                            themeImportedMessage
                        }
                    } catch (_: SettingsImportException) {
                        themeInvalidMessage
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        readFailedMessage
                    }
                snackbarHostState.showSnackbar(message)
            }
        }

    // Import de police : OpenDocument, le fichier est copié dans filesDir/fonts.
    val importFontLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val message =
                    if (viewModel.installFont(uri)) {
                        fontInstalledMessage
                    } else {
                        fontInstallFailedMessage
                    }
                snackbarHostState.showSnackbar(message)
            }
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
        ) {
            EditorSection(
                fontSize = settings.editorFontSize,
                wordWrap = settings.editorWordWrap,
                autoClose = settings.autoCloseBrackets,
                autoIndent = settings.autoIndent,
                minimap = settings.minimap,
                onFontSizeChange = viewModel::setFontSize,
                onWordWrapChange = viewModel::setWordWrap,
                onAutoCloseChange = viewModel::setAutoCloseBrackets,
                onAutoIndentChange = viewModel::setAutoIndent,
                onMinimapChange = viewModel::setMinimap,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            PreviewSection(
                debounceMs = settings.previewDebounceMs,
                onDebounceChange = viewModel::setPreviewDebounce,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            AppearanceSection(
                dynamicColor = settings.useDynamicColor,
                onDynamicColorChange = viewModel::setDynamicColor,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            FontsSection(
                fonts = fonts,
                selectedFontId = settings.editorFontId,
                onSelectFont = viewModel::setEditorFont,
                onDeleteFont = viewModel::deleteFont,
                onImportFont = { importFontLauncher.launch(FONT_MIME) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            ThemeSection(
                themePreset = settings.themePreset,
                customThemeJson = settings.customThemeJson,
                onPresetChange = viewModel::setThemePreset,
                onImportTheme = { importThemeLauncher.launch(JSON_MIME) },
                onResetTheme = viewModel::resetTheme,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            BackupSection(
                onExport = { exportLauncher.launch(EXPORT_SUGGESTED_NAME) },
                onImport = { importSettingsLauncher.launch(JSON_MIME) },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            AboutSection()
        }
    }
}

/** Lit un fichier texte via [android.content.ContentResolver] (hors thread principal). */
private suspend fun readTextOrNull(
    context: Context,
    uri: Uri,
): String? =
    withContext(Dispatchers.IO) {
        context.contentResolver
            .openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
    }

@Composable
private fun EditorSection(
    fontSize: Float,
    wordWrap: Boolean,
    autoClose: Boolean,
    autoIndent: Boolean,
    minimap: Boolean,
    onFontSizeChange: (Int) -> Unit,
    onWordWrapChange: (Boolean) -> Unit,
    onAutoCloseChange: (Boolean) -> Unit,
    onAutoIndentChange: (Boolean) -> Unit,
    onMinimapChange: (Boolean) -> Unit,
) {
    SettingsSection(title = stringResource(R.string.settings_editor)) {
        var pendingFontSize by remember(fontSize) { mutableFloatStateOf(fontSize) }
        Text(
            text = stringResource(R.string.settings_font_size, pendingFontSize.roundToInt()),
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = pendingFontSize,
            onValueChange = { pendingFontSize = it },
            onValueChangeFinished = { onFontSizeChange(pendingFontSize.roundToInt()) },
            valueRange = SettingsSnapshot.FONT_SIZE_MIN..SettingsSnapshot.FONT_SIZE_MAX,
            steps = (SettingsSnapshot.FONT_SIZE_MAX - SettingsSnapshot.FONT_SIZE_MIN).toInt() - 1,
            modifier = Modifier.fillMaxWidth(),
        )
        SettingsRow(
            title = stringResource(R.string.settings_word_wrap),
            supporting = stringResource(R.string.settings_word_wrap_desc),
        ) {
            Switch(checked = wordWrap, onCheckedChange = onWordWrapChange)
        }
        SettingsRow(
            title = stringResource(R.string.settings_auto_close),
            supporting = stringResource(R.string.settings_auto_close_desc),
        ) {
            Switch(checked = autoClose, onCheckedChange = onAutoCloseChange)
        }
        SettingsRow(
            title = stringResource(R.string.settings_auto_indent),
            supporting = stringResource(R.string.settings_auto_indent_desc),
        ) {
            Switch(checked = autoIndent, onCheckedChange = onAutoIndentChange)
        }
        SettingsRow(
            title = stringResource(R.string.settings_minimap),
            supporting = stringResource(R.string.settings_minimap_desc),
        ) {
            Switch(checked = minimap, onCheckedChange = onMinimapChange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSection(
    debounceMs: Long,
    onDebounceChange: (Long) -> Unit,
) {
    SettingsSection(title = stringResource(R.string.settings_preview_section)) {
        Text(
            text = stringResource(R.string.settings_preview_delay),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        // Une valeur hors des propositions (clé écrite ailleurs) surligne la
        // plus proche plutôt que de laisser la rangée entièrement désélectionnée.
        val selectedChoice =
            DEBOUNCE_CHOICES.minByOrNull { abs(it - debounceMs) }
                ?: DEBOUNCE_CHOICES.first()
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            DEBOUNCE_CHOICES.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == selectedChoice,
                    onClick = { onDebounceChange(choice) },
                    shape =
                        SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = DEBOUNCE_CHOICES.size,
                        ),
                ) {
                    Text(
                        text =
                            if (choice >= 1000) {
                                stringResource(R.string.settings_delay_seconds)
                            } else {
                                stringResource(R.string.settings_delay_ms, choice)
                            },
                    )
                }
            }
        }
    }
}

/**
 * Section Polices : installation de polices (TrueType/OpenType) et choix de
 * la police de l'éditeur.
 *
 * Les fichiers importés sont copiés dans `filesDir/fonts` : la liste affichée
 * est le contenu de ce dossier, et la police sélectionnée est mémorisée par
 * son identifiant (le nom du fichier).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FontsSection(
    fonts: List<FontRepository.InstalledFont>,
    selectedFontId: String?,
    onSelectFont: (String?) -> Unit,
    onDeleteFont: (String) -> Unit,
    onImportFont: () -> Unit,
) {
    SettingsSection(title = stringResource(R.string.settings_fonts)) {
        Text(
            text = stringResource(R.string.settings_editor_font),
            style = MaterialTheme.typography.bodyLarge,
        )
        var expanded by remember { mutableStateOf(false) }
        val selectedName = fonts.firstOrNull { it.id == selectedFontId }?.displayName ?: stringResource(R.string.settings_monospace_system)
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = selectedName,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier =
                    Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.settings_monospace_system)) },
                    onClick = {
                        onSelectFont(null)
                        expanded = false
                    },
                )
                fonts.forEach { font ->
                    DropdownMenuItem(
                        text = { Text(font.displayName) },
                        onClick = {
                            onSelectFont(font.id)
                            expanded = false
                        },
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.settings_installed_fonts),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (fonts.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_no_fonts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            fonts.forEach { font ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = font.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDeleteFont(font.id) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.settings_delete_font, font.displayName),
                        )
                    }
                }
            }
        }
        OutlinedButton(
            onClick = onImportFont,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_import_font))
        }
    }
}

@Composable
private fun AppearanceSection(
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    val dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SettingsSection(title = stringResource(R.string.settings_appearance)) {
        SettingsRow(
            title = stringResource(R.string.settings_dynamic_color),
            supporting =
                if (dynamicColorAvailable) {
                    stringResource(R.string.settings_dynamic_color_desc)
                } else {
                    stringResource(R.string.settings_dynamic_color_unavailable)
                },
        ) {
            Switch(
                checked = dynamicColor && dynamicColorAvailable,
                onCheckedChange = onDynamicColorChange,
                enabled = dynamicColorAvailable,
            )
        }
    }
}

/**
 * Section Thèmes : preset par défaut ou custom (importé), aperçu des couleurs
 * et purge du thème importé.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeSection(
    themePreset: String,
    customThemeJson: String?,
    onPresetChange: (String) -> Unit,
    onImportTheme: () -> Unit,
    onResetTheme: () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val custom =
        remember(customThemeJson) {
            customThemeJson?.let(CustomTheme::fromJsonOrNull)
        }
    val hasCustom = customThemeJson != null
    SettingsSection(title = stringResource(R.string.settings_themes)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = themePreset == SettingsRepository.THEME_PRESET_DEFAULT,
                onClick = { onPresetChange(SettingsRepository.THEME_PRESET_DEFAULT) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) {
                Text(stringResource(R.string.settings_theme_default))
            }
            SegmentedButton(
                selected = themePreset == SettingsRepository.THEME_PRESET_CUSTOM,
                onClick = { onPresetChange(SettingsRepository.THEME_PRESET_CUSTOM) },
                enabled = hasCustom,
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) {
                Text(stringResource(R.string.settings_theme_custom))
            }
        }
        Text(
            text = stringResource(R.string.settings_preview_label),
            style = MaterialTheme.typography.bodyLarge,
        )
        SwatchRow(label = stringResource(R.string.settings_light), colors = themeSwatches(custom, dark = false))
        SwatchRow(label = stringResource(R.string.settings_dark), colors = themeSwatches(custom, dark = true))
        OutlinedButton(
            onClick = onImportTheme,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_import_theme))
        }
        OutlinedButton(
            onClick = onResetTheme,
            enabled = hasCustom,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_reset_theme))
        }
    }
}

/** Rangée de 5 pastilles de couleur (rôles primary, secondary, surface, background, error). */
@Composable
private fun SwatchRow(
    label: String,
    colors: List<Color>,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            colors.forEach { color ->
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .background(color, CircleShape),
                )
            }
        }
    }
}

/** Section Sauvegarde : export/import des réglages au format JSON. */
@Composable
private fun BackupSection(
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    SettingsSection(title = stringResource(R.string.settings_backup)) {
        Text(
            text = stringResource(R.string.settings_backup_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onExport,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_export))
        }
        OutlinedButton(
            onClick = onImport,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_import))
        }
    }
}

@Composable
private fun AboutSection() {
    SettingsSection(title = stringResource(R.string.settings_about)) {
        Text(
            text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.settings_tagline),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        content()
    }
}

@Composable
private fun SettingsRow(
    title: String,
    supporting: String? = null,
    trailing: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        trailing()
    }
}
