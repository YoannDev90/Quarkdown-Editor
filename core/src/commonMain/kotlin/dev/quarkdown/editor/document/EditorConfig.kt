package dev.quarkdown.editor.document

import java.io.File
import java.io.InputStream

/**
 * Préférences d'éditeur résolues depuis un fichier `.editorconfig`.
 *
 * @property useSpaces indentation en espaces (indent_style = space) ; false = tabulations
 * @property indentSize largeur d'indentation (indent_size, à défaut tab_width, sinon 4)
 * @property trimTrailing supprime les espaces en fin de ligne à la sauvegarde
 * @property finalNewline ajoute une ligne finale à la sauvegarde
 */
data class EditorConfigPrefs(
    val useSpaces: Boolean = true,
    val indentSize: Int = 4,
    val trimTrailing: Boolean = false,
    val finalNewline: Boolean = false,
)

/**
 * Applique les réglages de sauvegarde au texte envoyé sur disque.
 *
 * Point unique d'application (sauvegarde débouncée, manuelle, flush d'onglet,
 * sortie de l'application) : le buffer affiché n'est pas modifié, seule l'écriture
 * est normalisée.
 */
fun String.applyEditorConfig(prefs: EditorConfigPrefs): String {
    var result = this
    // Préserve les fins de ligne CRLF du document : `lineSequence()` normalise
    // sinon tout en LF dès que le trim est actif.
    val newline = if (contains("\r\n")) "\r\n" else "\n"
    if (prefs.trimTrailing) {
        result = result.lineSequence().joinToString(newline) { it.trimEnd() }
    }
    if (prefs.finalNewline && result.isNotEmpty() && !result.endsWith("\n")) {
        result += newline
    }
    return result
}

/**
 * Lecture et résolution du `.editorconfig` d'un document — **best-effort, jamais d'erreur**.
 *
 * Parser pur et maison (zéro dépendance) : sections globales simples
 * (`*`, `*.qd`, `*.md`, `*.markdown`…), clés `indent_style`, `indent_size`,
 * `tab_width`, `trim_trailing_whitespace`, `insert_final_newline`, commentaires
 * `#` et `;`, clés inconnues ignorées, entrée corrompue = défauts.
 *
 * Cette moitié est plateforme-neutre (parsing + lecture d'un fichier voisin).
 * La résolution d'une URI `content://` (arbre SAF) est portée par chaque
 * plateforme : voir `EditorConfigResolver` côté Android.
 */
object EditorConfig {
    /** Nom du fichier de configuration. */
    const val NAME = ".editorconfig"

    /** Taille maximale lue (garde mémoire contre un fichier aberrant). */
    const val MAX_BYTES = 64L * 1024

    /**
     * Parse [text] pour [fileName] (basename : `note.qd`, `*.md`…).
     * Les sections correspondantes s'appliquent dans l'ordre : la dernière
     * occurrence d'une clé gagne. Jamais d'exception.
     */
    fun parse(
        text: String,
        fileName: String,
    ): EditorConfigPrefs {
        var useSpaces = true
        var indentSize: Int? = null
        var tabWidth: Int? = null
        var trimTrailing = false
        var finalNewline = false
        var applies = true

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue

            if (line.startsWith("[") && line.endsWith("]")) {
                applies = sectionMatches(line.substring(1, line.length - 1).trim(), fileName)
                continue
            }

            val separator = line.indexOf('=')
            if (separator < 0 || !applies) continue

            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim().lowercase()
            if (value.isEmpty()) continue

            when (key) {
                "indent_style" ->
                    when (value) {
                        "space" -> useSpaces = true
                        "tab" -> useSpaces = false
                    }
                // `indent_size = tab` = « la même valeur que tab_width ».
                "indent_size" -> if (value != "tab") indentSize = value.toIntOrNull()?.takeIf { it > 0 }
                "tab_width" -> tabWidth = value.toIntOrNull()?.takeIf { it > 0 }
                "trim_trailing_whitespace" -> parseBoolean(value)?.let { trimTrailing = it }
                "insert_final_newline" -> parseBoolean(value)?.let { finalNewline = it }
                else -> Unit // clé inconnue : ignorée
            }
        }

        return EditorConfigPrefs(
            useSpaces = useSpaces,
            indentSize = indentSize ?: tabWidth ?: EditorConfigPrefs().indentSize,
            trimTrailing = trimTrailing,
            finalNewline = finalNewline,
        )
    }

    /**
     * Lit le `.editorconfig` situé dans le répertoire parent de [filePath]
     * (chemin disque `file://`). Null si absent, illisible ou trop grand.
     */
    fun readBesideFile(filePath: String): String? {
        val parent = File(filePath).parentFile ?: return null
        val file = File(parent, NAME)
        if (!file.isFile || file.length() > MAX_BYTES) return null
        return runCatching { file.inputStream().use { readCapped(it) } }.getOrNull()
    }

    /** Lit au plus [MAX_BYTES] — garde mémoire contre un `.editorconfig` aberrant. */
    fun readCapped(stream: InputStream): String {
        val reader = stream.bufferedReader(Charsets.UTF_8)
        val builder = StringBuilder()
        val buffer = CharArray(4096)
        while (builder.length < MAX_BYTES) {
            val read = reader.read(buffer)
            if (read < 0) break
            builder.append(buffer, 0, read)
        }
        return builder.toString()
    }

    /**
     * Id du répertoire parent d'un id document SAF
     * (`primary:Download/note.qd` → `primary:Download`) ; null si la forme est inconnue.
     */
    fun parentDocumentId(documentId: String): String? {
        val slash = documentId.lastIndexOf('/')
        if (slash in 1 until documentId.length) return documentId.substring(0, slash)
        val colon = documentId.lastIndexOf(':')
        if (colon in 1 until documentId.length - 1) return documentId.substring(0, colon)
        return null
    }

    private fun parseBoolean(value: String): Boolean? =
        when (value) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }

    /** `*` généralise ; `*.qd` finit par l'extension ; sinon égalité de basename. */
    private fun sectionMatches(
        section: String,
        fileName: String,
    ): Boolean {
        if (section == "*") return true
        if (section.startsWith("*.")) return fileName.endsWith(section.substring(1), ignoreCase = true)
        return fileName.equals(section, ignoreCase = true)
    }
}
