package dev.quarkdown.editor.android.export

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Erreur d'export HTML avec message destiné à l'utilisateur.
 */
class HtmlExportException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Exporte la compilation Quarkdown en un fichier HTML **autonome**.
 *
 * La sortie de [dev.quarkdown.editor.android.compiler.QdCompiler] référence ses ressources
 * (KaTeX, highlight.js, thème…) par des chemins relatifs vers `lib/`, `script/` et
 * `theme/` — souvent des liens symboliques vers l'installation. Un tel dossier ne
 * peut pas être partagé tel quel : [HtmlExporter] réécrit donc le document en
 * inlinant chaque `<script src>`, `<link rel="stylesheet">` (avec leurs `@import`
 * et `url(...)` récursifs, convertis en data-URI base64) et `<img src>` relatif.
 */
class HtmlExporter(
    context: Context,
) {
    private val appContext = context.applicationContext

    /**
     * Écrit dans le cache un fichier HTML autonome dérivé de [sourceHtml]
     * (un `index.html` compilé et ses ressources siblings).
     *
     * @param title titre du document, utilisé pour nommer le fichier ; si null,
     *        le `<title>` du HTML est extrait, sinon un nom par défaut est utilisé.
     * @return le fichier exporté sous `cacheDir/exports/`.
     */
    suspend fun exportHtml(
        sourceHtml: File,
        title: String? = null,
    ): File =
        withContext(Dispatchers.IO) {
            if (!sourceHtml.isFile) {
                throw HtmlExportException("Le document compilé est introuvable.")
            }
            val baseDir =
                sourceHtml.parentFile
                    ?: throw HtmlExportException("Dossier de compilation introuvable.")

            val raw = sourceHtml.readText()
            val standalone = inlineHtml(raw, baseDir)

            val name = sanitizeFileName(title ?: extractTitle(standalone) ?: DEFAULT_FILE_NAME)
            val outDir = File(appContext.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
            val outFile = File(outDir, "$name-${System.currentTimeMillis()}.html")
            outFile.writeText(standalone)
            outFile
        }

    /**
     * Exporte puis partage le document via `Intent.ACTION_SEND` et un
     * `FileProvider` d'autorité `${applicationId}.fileprovider`.
     *
     * @throws HtmlExportException si le fichier échappe aux chemins exposés par
     *         le `FileProvider` (fichier hors `cacheDir/exports/`) ou si le
     *         `<provider>` du Manifest est mal configuré (défensive).
     */
    suspend fun shareHtml(
        sourceHtml: File,
        title: String? = null,
    ) {
        val file = exportHtml(sourceHtml, title)
        val uri =
            try {
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            } catch (e: IllegalArgumentException) {
                throw HtmlExportException(
                    "Le fichier exporté n'est pas exposable par le FileProvider " +
                        "(vérifier le <provider> du Manifest et res/xml/file_paths.xml).",
                    e,
                )
            }

        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, file.nameWithoutExtension)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        val chooser =
            Intent.createChooser(send, "Partager le document").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        appContext.startActivity(chooser)
    }

    /** Remplace les références relatives de [html] par du contenu inliné. */
    private fun inlineHtml(
        html: String,
        baseDir: File,
    ): String {
        var result =
            SCRIPT_SRC_REGEX.replace(html) { match ->
                val src = match.groupValues[1]
                val file = resolveLocal(baseDir, src) ?: return@replace match.value
                // Échappe toute fermeture anticipée de balise depuis le JS inliné.
                val js = file.readText().replace("</script", "<\\/script")
                "<script>$js</script>"
            }
        result =
            LINK_TAG_REGEX.replace(result) { match ->
                val tag = match.value
                if (!tag.contains("stylesheet")) return@replace tag
                val href = HREF_ATTR_REGEX.find(tag)?.groupValues?.get(1) ?: return@replace tag
                val file = resolveLocal(baseDir, href) ?: return@replace tag
                val css = inlineCss(file.readText(), file.parentFile ?: baseDir, mutableSetOf(file.canonicalPath))
                "<style>\n$css\n</style>"
            }
        result =
            IMG_SRC_REGEX.replace(result) { match ->
                val src = match.groupValues[1]
                val file = resolveLocal(baseDir, src) ?: return@replace match.value
                val dataUri = toDataUri(file) ?: return@replace match.value
                match.value.replaceFirst(src, dataUri)
            }
        return result
    }

    /**
     * Inlina une feuille de style : résout `@import` (récursif, cyclique-proof)
     * et convertit les `url(...)` locales en data-URI.
     */
    private fun inlineCss(
        css: String,
        cssDir: File,
        seen: MutableSet<String>,
    ): String {
        var result =
            IMPORT_REGEX.replace(css) { match ->
                val ref = match.groupValues[1]
                val file = resolveLocal(cssDir, ref) ?: return@replace match.value
                val key = file.canonicalPath
                if (key in seen) return@replace ""
                seen += key
                inlineCss(file.readText(), file.parentFile ?: cssDir, seen)
            }
        result =
            URL_REGEX.replace(result) { match ->
                val ref = match.groupValues[1]
                if (ref.startsWith("data:") ||
                    ref.startsWith("http:") ||
                    ref.startsWith("https:") ||
                    ref.startsWith("//")
                ) {
                    return@replace match.value
                }
                val file = resolveLocal(cssDir, ref) ?: return@replace match.value
                val dataUri = toDataUri(file) ?: return@replace match.value
                """url("$dataUri")"""
            }
        return result
    }

    /**
     * Résout une référence relative de [baseDir], ou null si absente, hors du
     * dossier de compilation, ou trop volumineuse pour être inlinée.
     *
     * La containment est **lexicale** (`Path.normalize()`, sans résoudre les
     * liens) : elle bloque les traversées `../` tout en conservant les symlinks
     * du runtime posés par le compilateur. Un fichier dépassant
     * [MAX_INLINE_BYTES] est laissé en référence externe plutôt que de risquer
     * un OOM à l'encodage base64.
     */
    private fun resolveLocal(
        baseDir: File,
        ref: String,
    ): File? {
        val cleaned = ref.substringBefore('?').substringBefore('#').removePrefix("./")
        if (cleaned.isEmpty() || cleaned.startsWith("/")) return null
        val base = runCatching { baseDir.absoluteFile.toPath().normalize() }.getOrNull() ?: return null
        val target = runCatching { File(baseDir, cleaned).absoluteFile.toPath().normalize() }.getOrNull() ?: return null
        if (!target.startsWith(base)) return null
        val file = target.toFile()
        return file.takeIf { it.isFile && it.length() <= MAX_INLINE_BYTES }
    }

    private fun toDataUri(file: File): String? {
        val mime = MIME_TYPES[file.extension.lowercase()] ?: "application/octet-stream"
        val base64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        return "data:$mime;base64,$base64"
    }

    private fun extractTitle(html: String): String? =
        TITLE_REGEX
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.takeIf { it.isNotBlank() }

    private fun sanitizeFileName(raw: String): String {
        val sanitized =
            raw
                .lowercase()
                .replace(UNSAFE_FILENAME_CHARS, "-")
                .trim('-')
                .take(MAX_FILENAME_LENGTH)
                .trim('-')
        return sanitized.ifEmpty { DEFAULT_FILE_NAME }
    }

    companion object {
        /** Sous-dossier du cache recevant les exports. */
        const val EXPORT_DIR_NAME = "exports"

        private const val DEFAULT_FILE_NAME = "quarkdown-document"
        private const val MAX_FILENAME_LENGTH = 64

        /** Plafond d'inlining par ressource (évite un OOM base64 sur un gros média). */
        private const val MAX_INLINE_BYTES = 8L * 1024 * 1024
        private val UNSAFE_FILENAME_CHARS = Regex("""[^a-z0-9àâäéèêëïîôùûüç]+""")
        private val TITLE_REGEX = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
        private val SCRIPT_SRC_REGEX =
            Regex("""<script\b[^>]*\bsrc="([^"]+)"[^>]*>\s*</script>""", RegexOption.IGNORE_CASE)
        private val LINK_TAG_REGEX = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val HREF_ATTR_REGEX = Regex("""\bhref="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val IMG_SRC_REGEX =
            Regex("""<img\b[^>]*\bsrc="([^"]+)"[^>]*>""", RegexOption.IGNORE_CASE)
        private val IMPORT_REGEX =
            Regex("""@import\s+(?:url\(\s*)?['"]?([^'")\s]+)['"]?\s*\)?\s*;""", RegexOption.IGNORE_CASE)
        private val URL_REGEX =
            Regex("""url\(\s*['"]?([^'")]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)

        private val MIME_TYPES =
            mapOf(
                "css" to "text/css",
                "js" to "application/javascript",
                "json" to "application/json",
                "woff2" to "font/woff2",
                "woff" to "font/woff",
                "ttf" to "font/ttf",
                "otf" to "font/otf",
                "png" to "image/png",
                "jpg" to "image/jpeg",
                "jpeg" to "image/jpeg",
                "gif" to "image/gif",
                "svg" to "image/svg+xml",
                "webp" to "image/webp",
                "ico" to "image/x-icon",
            )
    }
}
