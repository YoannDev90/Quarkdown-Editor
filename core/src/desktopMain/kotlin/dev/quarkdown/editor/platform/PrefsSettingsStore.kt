package dev.quarkdown.editor.platform

import dev.quarkdown.editor.settings.AppSettings
import dev.quarkdown.editor.settings.RecentDocument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID
import java.util.prefs.Preferences

/**
 * [SettingsStore] desktop fondé sur `java.util.prefs`.
 *
 * Le nœud est injectable (nœud dédié dans les tests) ; l'état est mémoire-mis
 * à jour à chaque écriture, donc les flows émettent sans abonnement DataStore.
 * Les documents récents utilisent le même format de sérialisation que
 * l'implémentation Android : lignes `id|nom|horodatage|uri`, max 20, en-tête
 * pour la plus récente.
 */
class PrefsSettingsStore(
    private val node: Preferences = Preferences.userRoot().node(NODE_PATH),
) : SettingsStore {
    private val state = MutableStateFlow(readSettings())
    private val recentState = MutableStateFlow(readRecents())

    override val settings: Flow<AppSettings>
        get() = state

    override val recentDocuments: Flow<List<RecentDocument>>
        get() = recentState

    override suspend fun setEditorFontSize(size: Float) {
        node.putFloat(KEY_FONT_SIZE, size)
        state.value = state.value.copy(editorFontSize = size)
    }

    override suspend fun setPreviewDebounce(ms: Long) {
        node.putLong(KEY_DEBOUNCE, ms)
        state.value = state.value.copy(previewDebounceMs = ms)
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        node.putBoolean(KEY_DYNAMIC_COLOR, enabled)
        state.value = state.value.copy(useDynamicColor = enabled)
    }

    override suspend fun setWordWrap(enabled: Boolean) {
        node.putBoolean(KEY_WORD_WRAP, enabled)
        state.value = state.value.copy(editorWordWrap = enabled)
    }

    override suspend fun setAutoCloseBrackets(enabled: Boolean) {
        node.putBoolean(KEY_AUTO_CLOSE, enabled)
        state.value = state.value.copy(autoCloseBrackets = enabled)
    }

    override suspend fun setAutoIndent(enabled: Boolean) {
        node.putBoolean(KEY_AUTO_INDENT, enabled)
        state.value = state.value.copy(autoIndent = enabled)
    }

    override suspend fun setMinimap(enabled: Boolean) {
        node.putBoolean(KEY_MINIMAP, enabled)
        state.value = state.value.copy(minimap = enabled)
    }

    override suspend fun setThemePreset(preset: String) {
        // Même règle que l'impl Android : seul « custom » est persisté.
        if (preset == AppSettings.THEME_PRESET_CUSTOM) {
            node.put(KEY_THEME_PRESET, preset)
        } else {
            node.remove(KEY_THEME_PRESET)
        }
        state.value =
            state.value.copy(
                themePreset =
                    if (preset == AppSettings.THEME_PRESET_CUSTOM) {
                        preset
                    } else {
                        AppSettings.THEME_PRESET_DEFAULT
                    },
            )
    }

    override suspend fun setCustomTheme(json: String?) {
        val normalized = json?.takeIf { it.isNotBlank() }
        if (normalized == null) {
            node.remove(KEY_CUSTOM_THEME)
        } else {
            node.put(KEY_CUSTOM_THEME, normalized)
        }
        state.value = state.value.copy(customThemeJson = normalized)
    }

    override suspend fun addRecentDocument(
        name: String,
        uri: String?,
    ) {
        val current = recentState.value.toMutableList()
        current.removeAll { it.name == name && it.uri == uri }
        current.add(
            0,
            RecentDocument(
                id = UUID.randomUUID().toString(),
                name = name,
                lastOpened = System.currentTimeMillis(),
                uri = uri,
            ),
        )
        persistRecents(current.take(MAX_RECENT_DOCUMENTS))
    }

    override suspend fun removeRecentDocument(id: String) {
        persistRecents(recentState.value.filterNot { it.id == id })
    }

    private fun persistRecents(recents: List<RecentDocument>) {
        recentState.value = recents
        if (recents.isEmpty()) {
            node.remove(KEY_RECENTS)
        } else {
            node.put(KEY_RECENTS, recents.joinToString("\n", transform = ::serializeRecent))
        }
    }

    private fun readSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            editorFontSize = node.getFloat(KEY_FONT_SIZE, defaults.editorFontSize),
            previewDebounceMs = node.getLong(KEY_DEBOUNCE, defaults.previewDebounceMs),
            useDynamicColor = node.getBoolean(KEY_DYNAMIC_COLOR, defaults.useDynamicColor),
            editorWordWrap = node.getBoolean(KEY_WORD_WRAP, defaults.editorWordWrap),
            autoCloseBrackets = node.getBoolean(KEY_AUTO_CLOSE, defaults.autoCloseBrackets),
            autoIndent = node.getBoolean(KEY_AUTO_INDENT, defaults.autoIndent),
            minimap = node.getBoolean(KEY_MINIMAP, defaults.minimap),
            themePreset = node.get(KEY_THEME_PRESET, defaults.themePreset),
            customThemeJson = node.get(KEY_CUSTOM_THEME, defaults.customThemeJson),
        )
    }

    private fun readRecents(): List<RecentDocument> =
        node
            .get(KEY_RECENTS, "")
            .split("\n")
            .filter { it.isNotEmpty() }
            .mapNotNull(::parseRecent)

    private fun serializeRecent(doc: RecentDocument): String =
        listOf(doc.id, doc.name, doc.lastOpened.toString(), doc.uri ?: "").joinToString("|")

    private fun parseRecent(raw: String): RecentDocument? {
        val parts = raw.split("|", limit = 4)
        if (parts.size < 4) return null
        return RecentDocument(
            id = parts[0],
            name = parts[1],
            lastOpened = parts[2].toLongOrNull() ?: 0L,
            uri = parts[3].ifEmpty { null },
        )
    }

    companion object {
        private const val NODE_PATH = "dev/quarkdown/editor"
        private const val MAX_RECENT_DOCUMENTS = 20

        private const val KEY_FONT_SIZE = "editorFontSize"
        private const val KEY_DEBOUNCE = "previewDebounceMs"
        private const val KEY_DYNAMIC_COLOR = "useDynamicColor"
        private const val KEY_WORD_WRAP = "editorWordWrap"
        private const val KEY_AUTO_CLOSE = "autoCloseBrackets"
        private const val KEY_AUTO_INDENT = "autoIndent"
        private const val KEY_MINIMAP = "minimap"
        private const val KEY_THEME_PRESET = "themePreset"
        private const val KEY_CUSTOM_THEME = "customThemeJson"
        private const val KEY_RECENTS = "recentDocuments"
    }
}
