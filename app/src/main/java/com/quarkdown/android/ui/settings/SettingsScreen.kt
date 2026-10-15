package com.quarkdown.android.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quarkdown.android.BuildConfig
import kotlin.math.abs
import kotlin.math.roundToInt

private const val FONT_SIZE_MIN = 10f
private const val FONT_SIZE_MAX = 24f
private val DEBOUNCE_CHOICES = listOf(250L, 500L, 1000L)

/**
 * Écran des réglages applicatifs : éditeur, preview, apparence, à propos.
 *
 * Les valeurs sont persistées via [SettingsViewModel] (DataStore) et se
 * répercutent immédiatement sur le thème et l'éditeur.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Réglages") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Retour",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            EditorSection(
                fontSize = settings.editorFontSize,
                wordWrap = settings.editorWordWrap,
                autoClose = settings.autoCloseBrackets,
                autoIndent = settings.autoIndent,
                onFontSizeChange = viewModel::setFontSize,
                onWordWrapChange = viewModel::setWordWrap,
                onAutoCloseChange = viewModel::setAutoCloseBrackets,
                onAutoIndentChange = viewModel::setAutoIndent,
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
            AboutSection()
        }
    }
}

@Composable
private fun EditorSection(
    fontSize: Float,
    wordWrap: Boolean,
    autoClose: Boolean,
    autoIndent: Boolean,
    onFontSizeChange: (Int) -> Unit,
    onWordWrapChange: (Boolean) -> Unit,
    onAutoCloseChange: (Boolean) -> Unit,
    onAutoIndentChange: (Boolean) -> Unit,
) {
    SettingsSection(title = "Éditeur") {
        var pendingFontSize by remember(fontSize) { mutableFloatStateOf(fontSize) }
        Text(
            text = "Taille de police — ${pendingFontSize.roundToInt()} sp",
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = pendingFontSize,
            onValueChange = { pendingFontSize = it },
            onValueChangeFinished = { onFontSizeChange(pendingFontSize.roundToInt()) },
            valueRange = FONT_SIZE_MIN..FONT_SIZE_MAX,
            steps = (FONT_SIZE_MAX - FONT_SIZE_MIN).toInt() - 1,
            modifier = Modifier.fillMaxWidth(),
        )
        SettingsRow(
            title = "Retour à la ligne",
            supporting = "Coupe les lignes trop longues à l'écran",
        ) {
            Switch(checked = wordWrap, onCheckedChange = onWordWrapChange)
        }
        SettingsRow(
            title = "Fermeture automatique",
            supporting = "Complete (, [, { et les guillemets",
        ) {
            Switch(checked = autoClose, onCheckedChange = onAutoCloseChange)
        }
        SettingsRow(
            title = "Indentation automatique",
            supporting = "Reprend l'indentation de la ligne précédente",
        ) {
            Switch(checked = autoIndent, onCheckedChange = onAutoIndentChange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSection(
    debounceMs: Long,
    onDebounceChange: (Long) -> Unit,
) {
    SettingsSection(title = "Aperçu") {
        Text(
            text = "Délai avant recompilation",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        // Une valeur hors des propositions (clé écrite ailleurs) surligne la
        // plus proche plutôt que de laisser la rangée entièrement désélectionnée.
        val selectedChoice = DEBOUNCE_CHOICES.minByOrNull { abs(it - debounceMs) }
            ?: DEBOUNCE_CHOICES.first()
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            DEBOUNCE_CHOICES.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == selectedChoice,
                    onClick = { onDebounceChange(choice) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = DEBOUNCE_CHOICES.size,
                    ),
                ) {
                    Text(text = if (choice >= 1000) "1 s" else "$choice ms")
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    val dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SettingsSection(title = "Apparence") {
        SettingsRow(
            title = "Couleurs dynamiques",
            supporting = if (dynamicColorAvailable) {
                "Material You, à partir de votre fond d'écran"
            } else {
                "Non disponible (Android 12+ requis)"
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

@Composable
private fun AboutSection() {
    SettingsSection(title = "À propos") {
        Text(
            text = "Quarkdown ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "Éditeur Quarkdown pour Android",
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
        modifier = Modifier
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
