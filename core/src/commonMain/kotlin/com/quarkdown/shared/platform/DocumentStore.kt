package com.quarkdown.shared.platform

import kotlinx.coroutines.flow.Flow

/**
 * Accès abstrait au document ouvert : lecture, écriture et état courant.
 *
 * Les URIs sont des chaînes (`file://…`, `content://…`) pour rester communes
 * aux plateformes ; le découpage concret (SAF sur Android, `java.io.File` sur
 * desktop) vit dans les source sets de plateforme.
 */
interface DocumentStore {
    /** Lit le contenu UTF-8 du document [uri], ou null si illisible. */
    suspend fun readText(uri: String): String?

    /** Écrit [content] en UTF-8 sur [uri]. */
    suspend fun writeText(
        uri: String,
        content: String,
    )

    /** Nom d'affichage du document [uri] (null si indéterminé). */
    fun displayName(uri: String): String?

    /** Vrai si [uri] accepte l'écriture. */
    fun isWritable(uri: String): Boolean

    /** URI du document courant (null = aucun fichier ouvert). */
    val currentUri: Flow<String?>

    /** Mémorise le document courant ; `uri = null` l'efface. [name] est le nom d'affichage. */
    suspend fun saveCurrent(
        uri: String?,
        name: String?,
    )
}
