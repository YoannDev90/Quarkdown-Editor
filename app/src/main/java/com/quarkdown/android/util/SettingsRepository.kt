package com.quarkdown.android.util

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class RecentDocument(
    val id: String,
    val name: String,
    val lastOpened: Long,
    val uri: String? = null, // null = document interne
)

data class AppSettings(
    val editorFontSize: Float = 14f,
    val previewDebounceMs: Long = 500,
    val useDynamicColor: Boolean = true,
)

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.dataStore)

    companion object {
        private val KEY_FONT_SIZE = floatPreferencesKey("editor_font_size")
        private val KEY_PREVIEW_DEBOUNCE = longPreferencesKey("preview_debounce_ms")
        private val KEY_DYNAMIC_COLOR = stringPreferencesKey("use_dynamic_color")
        private val KEY_RECENT_DOCS = stringSetPreferencesKey("recent_documents")

        /** Taille de police par défaut de l'éditeur. */
        const val DEFAULT_FONT_SIZE = 14f

        /** Debounce par défaut de la preview, en millisecondes. */
        const val DEFAULT_PREVIEW_DEBOUNCE_MS = 500L

        /** Nombre maximal de documents récents conservés. */
        const val MAX_RECENT_DOCUMENTS = 20
    }

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            editorFontSize = prefs[KEY_FONT_SIZE] ?: DEFAULT_FONT_SIZE,
            previewDebounceMs = prefs[KEY_PREVIEW_DEBOUNCE] ?: DEFAULT_PREVIEW_DEBOUNCE_MS,
            useDynamicColor = prefs[KEY_DYNAMIC_COLOR]?.toBoolean() ?: true,
        )
    }

    val recentDocuments: Flow<List<RecentDocument>> = dataStore.data.map { prefs ->
        prefs[KEY_RECENT_DOCS]
            ?.map { parseRecentDoc(it) }
            ?.sortedByDescending { it.lastOpened }
            ?: emptyList()
    }

    suspend fun setEditorFontSize(size: Float) {
        dataStore.edit { it[KEY_FONT_SIZE] = size }
    }

    suspend fun setPreviewDebounce(ms: Long) {
        dataStore.edit { it[KEY_PREVIEW_DEBOUNCE] = ms }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled.toString() }
    }

    suspend fun addRecentDocument(name: String, uri: String? = null) {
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

    suspend fun removeRecentDocument(id: String) {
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
