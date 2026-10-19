package dev.quarkdown.editor.android.document

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Entrée de la liste des fichiers récents. */
data class RecentEntry(
    val uri: String,
    val displayName: String,
    val lastOpened: Long,
)

/**
 * Stocke la liste des fichiers récents (max 20, eviction FIFO).
 * Persistance dans le DataStore dédié `document_prefs` (partagé avec [DocumentRepository]).
 */
class RecentStore(
    private val context: Context,
) {
    companion object {
        private val KEY_RECENTS = stringSetPreferencesKey("recents")
        private const val MAX_ENTRIES = 20
        private const val SEP = "\u001F"
    }

    /** Liste des entrées récents, triées de la plus récente à la plus ancienne. */
    val recents: Flow<List<RecentEntry>> =
        context.documentDataStore.data.map { prefs ->
            prefs[KEY_RECENTS]
                ?.mapNotNull { deserialize(it) }
                ?.sortedByDescending { it.lastOpened }
                ?: emptyList()
        }

    /** Ajoute ou met à jour une entrée (même URI -> deplacee en tete). Evince la plus ancienne au-dela de [MAX_ENTRIES]. */
    suspend fun add(entry: RecentEntry) {
        context.documentDataStore.edit { prefs ->
            val current = prefs[KEY_RECENTS]?.mapNotNull { deserialize(it) }?.toMutableList() ?: mutableListOf()
            current.removeAll { it.uri == entry.uri }
            current.add(0, entry)
            prefs[KEY_RECENTS] = current.take(MAX_ENTRIES).map { serialize(it) }.toSet()
        }
    }

    /** Supprime une entree par URI. */
    suspend fun remove(uri: String) {
        context.documentDataStore.edit { prefs ->
            val current = prefs[KEY_RECENTS]?.mapNotNull { deserialize(it) } ?: emptyList()
            prefs[KEY_RECENTS] = current.filter { it.uri != uri }.map { serialize(it) }.toSet()
        }
    }

    private fun serialize(entry: RecentEntry): String = listOf(entry.uri, entry.displayName, entry.lastOpened.toString()).joinToString(SEP)

    private fun deserialize(raw: String): RecentEntry? {
        val parts = raw.split(SEP, limit = 3)
        return if (parts.size == 3) {
            RecentEntry(parts[0], parts[1], parts[2].toLongOrNull() ?: 0L)
        } else {
            null
        }
    }
}
