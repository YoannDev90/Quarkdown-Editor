package dev.quarkdown.editor.android.preview

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Bac à sable des WebView d'aperçu et d'export PDF.
 *
 * Un document est une entrée non fiable (Quarkdown expose `.html {}`, donc du
 * HTML non assaini, y compris `<script>`). La WebView doit pouvoir lire ses
 * ressources locales (runtime extrait, fichiers du dossier de compilation)
 * sans donner au script du document accès au reste du bac à sable applicatif
 * (documents, DataStore, polices, autres aperçus).
 *
 * Politique : seuls les `file://` **sous l'un des dossiers autorisés** et les
 * schémas internes (`data:`, `about:`, `blob:`) passent ; tout le reste est
 * bloqué. Les symlinks du runtime (dossier de compilation → installation) sont
 * conservés car la vérification est lexicale (`Path.normalize()` ne résout pas
 * les liens), pas canonique : elle bloque la traversée `../`, pas les liens
 * légitimes posés par le compilateur.
 */
internal object WebViewSandbox {
    private val INTERNAL_SCHEMES = setOf("data", "about", "blob")

    /** Vrai si [url] peut être chargée depuis une WebView confinée aux [roots]. */
    fun isAllowed(
        url: String,
        roots: List<File>,
    ): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = uri.scheme ?: return false
        if (scheme != "file") return scheme in INTERNAL_SCHEMES
        val path = uri.path ?: return false
        val target = runCatching { File(path).toPath().normalize() }.getOrNull() ?: return false
        return roots.any { root ->
            val rootPath = runCatching { root.absoluteFile.toPath().normalize() }.getOrNull()
            rootPath != null && target.startsWith(rootPath)
        }
    }

    /** Réponse vide opposée à une requête hors du bac à sable. */
    fun blocked(): WebResourceResponse = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}

/** Dossiers autorisés, mis à jour à chaque chargement depuis le thread principal. */
internal class SandboxRoots {
    @Volatile
    var value: List<File> = emptyList()
}
