package dev.quarkdown.editor.android.util

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.quarkdown.editor.platform.SettingsStore
import dev.quarkdown.editor.settings.AppSettings
import dev.quarkdown.editor.settings.RecentDocument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : SettingsStore {
    constructor(context: Context) : this(context.dataStore)

    companion object {
        private val KEY_FONT_SIZE = floatPreferencesKey("editor_font_size")
        private val KEY_PREVIEW_DEBOUNCE = longPreferencesKey("preview_debounce_ms")
        private val KEY_DYNAMIC_COLOR = stringPreferencesKey("use_dynamic_color")
        private val KEY_WORD_WRAP = booleanPreferencesKey("editor_word_wrap")
        private val KEY_AUTO_CLOSE = booleanPreferencesKey("editor_auto_close")
        private val KEY_AUTO_INDENT = booleanPreferencesKey("auto_indent")
        private val KEY_MINIMAP = booleanPreferencesKey("editor_minimap")
        private val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        private val KEY_CUSTOM_THEME = stringPreferencesKey("custom_theme")
        private val KEY_EDITOR_FONT = stringPreferencesKey("editor_font_id")
        private val KEY_RECENT_DOCS = stringSetPreferencesKey("recent_documents")

        /** Taille de police par défaut de l'éditeur. */
        const val DEFAULT_FONT_SIZE = AppSettings.DEFAULT_FONT_SIZE

        /** Debounce par défaut de la preview, en millisecondes. */
        const val DEFAULT_PREVIEW_DEBOUNCE_MS = AppSettings.DEFAULT_PREVIEW_DEBOUNCE_MS

        /** Nombre maximal de documents récents conservés. */
        const val MAX_RECENT_DOCUMENTS = 20

        /** Preset de thème par défaut (palettes intégrées à l'application). */
        const val THEME_PRESET_DEFAULT = AppSettings.THEME_PRESET_DEFAULT

        /** Preset de thème utilisateur (JSON importé depuis les réglages). */
        const val THEME_PRESET_CUSTOM = AppSettings.THEME_PRESET_CUSTOM

        @Volatile
        private var instance: SettingsRepository? = null

        /**
         * Instance unique de l'application, partagée par le thème et les ViewModels.
         * DataStore impose une seule instance par fichier : on ne passe jamais par
         * une seconde construction ailleurs.
         */
        fun getInstance(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
    }

    override val settings: Flow<AppSettings> =
        dataStore.data.map { prefs ->
            AppSettings(
                editorFontSize = prefs[KEY_FONT_SIZE] ?: DEFAULT_FONT_SIZE,
                previewDebounceMs = prefs[KEY_PREVIEW_DEBOUNCE] ?: DEFAULT_PREVIEW_DEBOUNCE_MS,
                useDynamicColor = prefs[KEY_DYNAMIC_COLOR]?.toBoolean() ?: true,
                editorWordWrap = prefs[KEY_WORD_WRAP] ?: true,
                autoCloseBrackets = prefs[KEY_AUTO_CLOSE] ?: true,
                autoIndent = prefs[KEY_AUTO_INDENT] ?: true,
                minimap = prefs[KEY_MINIMAP] ?: false,
                themePreset =
                    prefs[KEY_THEME_PRESET]
                        ?.takeIf { it == THEME_PRESET_DEFAULT || it == THEME_PRESET_CUSTOM }
                        ?: THEME_PRESET_DEFAULT,
                customThemeJson = prefs[KEY_CUSTOM_THEME]?.takeIf { it.isNotBlank() },
                editorFontId = prefs[KEY_EDITOR_FONT]?.takeIf { it.isNotBlank() },
            )
        }

    /** Taille de police de l'éditeur, en sp. */
    val editorFontSize: Flow<Float> = settings.map { it.editorFontSize }

    /** Debounce de la preview, en millisecondes. */
    val previewDebounceMs: Flow<Long> = settings.map { it.previewDebounceMs }

    /** Material You (couleurs dynamiques du système). */
    val dynamicColor: Flow<Boolean> = settings.map { it.useDynamicColor }

    /** Retour à la ligne forcé dans l'éditeur. */
    val wordWrap: Flow<Boolean> = settings.map { it.editorWordWrap }

    /** Fermeture automatique des paires de parenthèses/accolades/guillemets. */
    val autoCloseBrackets: Flow<Boolean> = settings.map { it.autoCloseBrackets }

    /** Indentation automatique au retour à la ligne. */
    val autoIndent: Flow<Boolean> = settings.map { it.autoIndent }

    /** Minimap de l'éditeur (contrat de composition : [dev.quarkdown.editor.android.ui.theme.LocalEditorMinimap]). */
    val minimap: Flow<Boolean> = settings.map { it.minimap }

    /** Preset de thème actif : [THEME_PRESET_DEFAULT] ou [THEME_PRESET_CUSTOM]. */
    val themePreset: Flow<String> = settings.map { it.themePreset }

    /** JSON du thème custom importé, ou null si aucun (ou purge). */
    val customTheme: Flow<String?> = settings.map { it.customThemeJson }

    override val recentDocuments: Flow<List<RecentDocument>> =
        dataStore.data.map { prefs ->
            prefs[KEY_RECENT_DOCS]
                ?.map { parseRecentDoc(it) }
                ?.sortedByDescending { it.lastOpened }
                ?: emptyList()
        }

    override suspend fun setEditorFontSize(size: Float) {
        dataStore.edit { it[KEY_FONT_SIZE] = size }
    }

    override suspend fun setPreviewDebounce(ms: Long) {
        dataStore.edit { it[KEY_PREVIEW_DEBOUNCE] = ms }
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled.toString() }
    }

    override suspend fun setWordWrap(enabled: Boolean) {
        dataStore.edit { it[KEY_WORD_WRAP] = enabled }
    }

    override suspend fun setAutoCloseBrackets(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CLOSE] = enabled }
    }

    override suspend fun setAutoIndent(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_INDENT] = enabled }
    }

    override suspend fun setMinimap(enabled: Boolean) {
        dataStore.edit { it[KEY_MINIMAP] = enabled }
    }

    /** Police de l'éditeur ; null = monospace système (la clé est purgée). */
    override suspend fun setEditorFont(id: String?) {
        dataStore.edit { prefs ->
            if (id.isNullOrBlank()) {
                prefs.remove(KEY_EDITOR_FONT)
            } else {
                prefs[KEY_EDITOR_FONT] = id
            }
        }
    }

    /**
     * Bascule le preset de thème. Seul [THEME_PRESET_CUSTOM] est persisté :
     * [THEME_PRESET_DEFAULT] est la valeur absente, donc la purge de la clé.
     */
    override suspend fun setThemePreset(preset: String) {
        dataStore.edit { prefs ->
            if (preset == THEME_PRESET_CUSTOM) {
                prefs[KEY_THEME_PRESET] = preset
            } else {
                prefs.remove(KEY_THEME_PRESET)
            }
        }
    }

    /** Stocke le JSON du thème custom, ou le purge si [json] est null/blank. */
    override suspend fun setCustomTheme(json: String?) {
        dataStore.edit { prefs ->
            if (json.isNullOrBlank()) {
                prefs.remove(KEY_CUSTOM_THEME)
            } else {
                prefs[KEY_CUSTOM_THEME] = json
            }
        }
    }

    /**
     * Restaure un instantané de réglages, valeur par valeur, via les setters
     * existants (une écriture DataStore par clé ; les flows émettent la mise à
     * jour pour toute l'application). Aucune écriture DataStore brute ici.
     */
    suspend fun apply(snapshot: SettingsSnapshot) {
        setEditorFontSize(snapshot.fontSize)
        setPreviewDebounce(snapshot.previewDebounceMs)
        setUseDynamicColor(snapshot.dynamicColor)
        setWordWrap(snapshot.wordWrap)
        setAutoCloseBrackets(snapshot.autoClose)
        setAutoIndent(snapshot.autoIndent)
        setMinimap(snapshot.minimap)
        setThemePreset(snapshot.themePreset)
        setCustomTheme(snapshot.customThemeJson)
    }

    override suspend fun addRecentDocument(
        name: String,
        uri: String?,
    ) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_RECENT_DOCS]?.map { parseRecentDoc(it) }?.toMutableList() ?: mutableListOf()
            // Remove existing with same name/uri
            current.removeAll { it.name == name && it.uri == uri }
            // Add new at beginning
            current.add(
                0,
                RecentDocument(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    lastOpened = System.currentTimeMillis(),
                    uri = uri,
                ),
            )
            // Keep only MAX_RECENT_DOCUMENTS most recent
            val trimmed = current.take(MAX_RECENT_DOCUMENTS)
            prefs[KEY_RECENT_DOCS] = trimmed.map { serializeRecentDoc(it) }.toSet()
        }
    }

    override suspend fun removeRecentDocument(id: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_RECENT_DOCS]?.map { parseRecentDoc(it) } ?: emptyList()
            val filtered = current.filter { it.id != id }
            prefs[KEY_RECENT_DOCS] = filtered.map { serializeRecentDoc(it) }.toSet()
        }
    }

    private fun serializeRecentDoc(doc: RecentDocument): String =
        listOf(doc.id, doc.name, doc.lastOpened.toString(), doc.uri ?: "").joinToString("|")

    private fun parseRecentDoc(str: String): RecentDocument {
        val parts = str.split("|", limit = 4)
        return RecentDocument(
            id = parts.getOrElse(0) { "" },
            name = parts.getOrElse(1) { "" },
            lastOpened = parts.getOrElse(2) { "0" }.toLongOrNull() ?: 0L,
            uri = parts.getOrElse(3) { "" }.ifEmpty { null },
        )
    }
}
