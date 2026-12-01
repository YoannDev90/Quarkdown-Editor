package dev.quarkdown.editor.android.document

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.quarkdown.editor.platform.DocumentStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/** DataStore partagé entre [DocumentRepository] et [RecentStore] (fichier unique `document_prefs`). */
internal val Context.documentDataStore: DataStore<Preferences> by preferencesDataStore(name = "document_prefs")

/**
 * Gère l'URI du document ouvert via SAF (Storage Access Framework).
 *
 * Stocke `currentUri` et `displayName` dans le DataStore dédié `document_prefs`,
 * et l'arbre SAF persisté dans ses propres SharedPreferences (`document_tree_prefs`).
 * Fournit les opérations de lecture/écriture sur `content://` et `file://`,
 * ainsi que la gestion des permissions persistables.
 *
 * Implémente le contrat partagé [DocumentStore] : les méthodes string de
 * l'interface déléguent aux équivalents `Uri` ci-dessous, sans changer le
 * comportement Android.
 */
class DocumentRepository(
    private val context: Context,
) : DocumentStore {
    companion object {
        private val KEY_CURRENT_URI = stringPreferencesKey("current_uri")
        private val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")

        /**
         * SharedPreferences maison pour l'arbre SAF (« Dossier… » / « Parcourir… »).
         * Volontairement distinct de [dev.quarkdown.editor.android.util.SettingsRepository]
         * (fichier d'un autre agent) et du DataStore `document_prefs` : ce n'est
         * pas un réglage, c'est une donnée d'ouverture.
         */
        private const val TREE_PREFS = "document_tree_prefs"
        private const val KEY_TREE_URI = "tree_uri"
    }

    private fun treePrefs(): SharedPreferences = context.getSharedPreferences(TREE_PREFS, Context.MODE_PRIVATE)

    /** URI de l'arbre SAF mémorisée (null = aucun « Parcourir… » possible). */
    fun persistedTreeUri(): String? = treePrefs().getString(KEY_TREE_URI, null)

    /** Mémorise l'arbre SAF choisi (`null` l'efface). */
    fun saveTreeUri(uri: String?) {
        treePrefs().edit().putString(KEY_TREE_URI, uri).apply()
    }

    /**
     * Vrai si un grant persisté de lecture existe encore pour [uriString]
     * (dossier ou fichier). Sert à n'offrir « Parcourir… » que si l'accès
     * à l'arbre mémorisé est toujours valide.
     */
    fun hasPersistedGrant(uriString: String): Boolean =
        try {
            val uri = Uri.parse(uriString)
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        } catch (_: Exception) {
            false
        }

    /** URI du document courant (null = mode fallback démo). */
    val uriFlow: Flow<String?> = context.documentDataStore.data.map { it[KEY_CURRENT_URI] }

    /** Nom d'affichage du document courant. */
    val displayNameFlow: Flow<String?> = context.documentDataStore.data.map { it[KEY_DISPLAY_NAME] }

    /** Enregistre l'URI courant. `uri = null` efface l'entrée (retour au fallback). */
    suspend fun saveUri(
        uri: String?,
        name: String?,
    ) {
        context.documentDataStore.edit { prefs ->
            if (uri == null) {
                prefs.remove(KEY_CURRENT_URI)
                prefs.remove(KEY_DISPLAY_NAME)
            } else {
                prefs[KEY_CURRENT_URI] = uri
                if (name != null) prefs[KEY_DISPLAY_NAME] = name
            }
        }
    }

    /**
     * Prend les permissions persistables (READ + WRITE) sur une URI `content://`.
     * Ignore les URIs `file://` (pas de permission SAF à prendre).
     *
     * Couvre aussi les **trees** : une URI issue de `OpenDocumentTree` est bien
     * `content://`, le grant READ+WRITE y est pris (il couvre ensuite tous les
     * documents enfants de l'arbre).
     */
    fun takePersistablePermission(uri: Uri) {
        if (uri.scheme != "content") return
        try {
            val resolver = context.contentResolver
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) {
            // URI non persistable — on continue sans garantie de réouverture.
        }
    }

    /** Lit le contenu UTF-8 d'une URI (`content://` via ContentResolver, `file://` via File). */
    fun readText(uri: Uri): String? =
        when (uri.scheme) {
            "content" ->
                context.contentResolver
                    .openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
            "file" ->
                uri.path?.let { path ->
                    val file = File(path)
                    if (file.exists()) file.readText() else null
                }
            else -> null
        }

    /**
     * Écrit [content] en UTF-8 sur une URI (mode "wt" = truncate pour `content://`).
     *
     * Lève si le provider n'ouvre pas de flux : sans cela, l'appelant marquerait
     * l'onglet sauvegardé alors que rien n'a été écrit (perte silencieuse).
     */
    fun writeText(
        uri: Uri,
        content: String,
    ) {
        when (uri.scheme) {
            "content" -> {
                val stream =
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw java.io.IOException("Flux d'écriture indisponible pour $uri")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            }
            "file" -> {
                val path = uri.path ?: throw java.io.IOException("Chemin de fichier absent pour $uri")
                File(path).writeText(content)
            }
        }
    }

    /** Résout le nom d'affichage d'une URI (OpenableColumns pour `content://`, lastPathSegment pour `file://`). */
    fun queryDisplayName(uri: Uri): String? =
        when (uri.scheme) {
            "content" ->
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            else -> uri.lastPathSegment
        }

    /**
     * Indique si l'URI autorise l'écriture (mode lecture seule SAF).
     *
     * `file://` : toujours vrai (le système de fichiers tranche à l'écriture).
     * `content://` : le grant persisté en lecture seule (fichier ouvert sans
     * permission d'écriture) donne false ; sans grant persisté, vrai (grant
     * temporaire en cours de vie ou provider sans contrôle de permission).
     */
    fun isWritable(uri: Uri): Boolean {
        if (uri.scheme != "content") return true
        return try {
            val grant =
                context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }
            grant?.isWritePermission ?: true
        } catch (_: Exception) {
            true
        }
    }

    // --- Contrat DocumentStore (URIs en chaînes) : simple délégation aux méthodes Uri. ---

    override suspend fun readText(uri: String): String? = readText(Uri.parse(uri))

    override suspend fun writeText(
        uri: String,
        content: String,
    ) = writeText(Uri.parse(uri), content)

    override fun displayName(uri: String): String? = queryDisplayName(Uri.parse(uri))

    override fun isWritable(uri: String): Boolean = isWritable(Uri.parse(uri))

    override val currentUri: Flow<String?>
        get() = uriFlow

    override suspend fun saveCurrent(
        uri: String?,
        name: String?,
    ) = saveUri(uri, name)
}
