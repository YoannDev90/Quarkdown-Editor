package dev.quarkdown.editor.android.document

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.quarkdown.editor.document.EditorConfig
import dev.quarkdown.editor.document.EditorConfigPrefs

/**
 * Résolution plateforme du `.editorconfig` d'un document ouvert — **best-effort,
 * jamais d'erreur** : toute exception retombe sur les défauts.
 *
 * La moitié plateforme-neutre (sections, clés, lecture du fichier voisin sur disque)
 * vit dans [dev.quarkdown.editor.document.EditorConfig] ; ce résolveur porte
 * uniquement la résolution d'une URI :
 *
 * - `file://` → répertoire parent via [EditorConfig.readBesideFile] ;
 * - `content://` sous un arbre SAF persisté → ids tree/document de
 *   [DocumentsContract] (recherche du `.editorconfig` frère).
 */
object EditorConfigResolver {
    /**
     * Résout les préférences du document [uriString] (nom affiché [fileName]).
     * Chemin unique, défensif : toute exception retombe sur les défauts.
     */
    fun resolve(
        context: Context,
        uriString: String?,
        fileName: String?,
    ): EditorConfigPrefs {
        if (uriString == null) return EditorConfigPrefs()
        return try {
            val uri = Uri.parse(uriString)
            val text =
                when (uri.scheme) {
                    "file" -> uri.path?.let { EditorConfig.readBesideFile(it) }
                    "content" -> readBesideTreeDocument(context, uri)
                    else -> null
                } ?: return EditorConfigPrefs()
            EditorConfig.parse(text, fileName ?: uri.lastPathSegment ?: "")
        } catch (_: Exception) {
            EditorConfigPrefs()
        }
    }

    /**
     * `.editorconfig` frère du document sous un tree SAF persisté : on remonte
     * d'un niveau via l'id document (`primary:Download/note.qd` →
     * `primary:Download`), on liste les enfants du parent et on lit celui dont
     * le nom vaut [EditorConfig.NAME]. Sans segment `tree/`, sans parent identifiable ou en
     * cas d'échec (grant absent, provider exotique) → null, donc défauts.
     */
    private fun readBesideTreeDocument(
        context: Context,
        uri: Uri,
    ): String? {
        val segments = uri.pathSegments
        val treeIndex = segments.indexOf("tree")
        if (treeIndex < 0 || treeIndex + 1 >= segments.size) return null
        val authority = uri.authority ?: return null

        val documentIndex =
            segments
                .withIndex()
                .firstOrNull { it.index > treeIndex && it.value == "document" }
                ?.index
        val documentId =
            if (documentIndex != null && documentIndex + 1 < segments.size) {
                segments[documentIndex + 1]
            } else {
                // URI de tree nue (issue du sélecteur de dossier).
                segments[treeIndex + 1]
            }
        val parentId = EditorConfig.parentDocumentId(documentId) ?: return null
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, segments[treeIndex + 1])
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parentUri, parentId)

        val resolver = context.contentResolver
        val childId =
            resolver
                .query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val nameIndex = 1
                    var found: String? = null
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameIndex) == EditorConfig.NAME) {
                            found = cursor.getString(0)
                            break
                        }
                    }
                    found
                } ?: return null

        val configUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
        return resolver.openInputStream(configUri)?.use { EditorConfig.readCapped(it) }
    }
}
