package dev.quarkdown.editor.document

import java.io.File

/**
 * Références à un fichier dans un document Quarkdown.
 *
 * Deux formes sont reconnues :
 * - les appels de fonction dont l'argument désigne un fichier
 *   (`.read {…}`, `.include {…}`, `.csv {…}`, `.bibliography {…}`) ;
 * - les liens markdown vers un fichier local (`[texte](fichier.qd)`).
 *
 * La détection est purement textuelle : elle ne dépend ni du compilateur ni
 * du système de fichiers, elle est donc testable seule.
 */
object DocumentReference {
    /**
     * Fonctions Quarkdown dont l'argument désigne un fichier.
     */
    val FILE_FUNCTIONS: Set<String> = setOf("read", "include", "csv", "bibliography")

    /** Appel de fonction : `.read {chemin}` (espace facultatif avant l'accolade). */
    private val FUNCTION_REFERENCE = Regex("""\.(read|include|csv|bibliography)\s*\{([^{}]*)}""")

    /** Lien markdown : `[texte](chemin)`. */
    private val MARKDOWN_LINK = Regex("""\[[^\]]*]\(([^()\s]+)\)""")

    /**
     * Chemin de fichier référencé sous le curseur [cursorOffset], ou null.
     *
     * Le curseur peut être sur la fonction, sur le chemin ou dans les
     * accolades : c'est l'appel complet qui compte comme référence. Les
     * ancres (`#id`) et les URL (`https://…`) sont ignorées — elles ne
     * désignent pas un fichier local.
     */
    fun fileReferenceAt(
        text: String,
        cursorOffset: Int,
    ): String? {
        val cursor = cursorOffset.coerceIn(0, text.length)
        for (match in FUNCTION_REFERENCE.findAll(text)) {
            // Le curseur doit être sur la fonction ou dans les accolades, pas
            // sur le point qui introduit l'appel.
            if (cursor <= match.range.first || cursor > match.range.last) continue
            val path = match.groupValues[2].trim()
            if (path.isNotEmpty()) return path
        }
        for (match in MARKDOWN_LINK.findAll(text)) {
            if (cursor !in match.range) continue
            val path = match.groupValues[1].trim()
            if (path.isEmpty() || path.startsWith("#") || path.contains("://")) continue
            return path
        }
        return null
    }

    /**
     * Résout le chemin référencé [path] dans le dossier [baseDirectory].
     *
     * Le résultat doit rester dans [baseDirectory] : une traversée de
     * répertoires (`../`) est refusée. Null si le chemin est invalide ou si
     * le fichier n'existe pas.
     */
    fun resolve(
        baseDirectory: File,
        path: String,
    ): File? {
        if (path.isBlank()) return null
        val base = runCatching { baseDirectory.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(base, path).canonicalFile }.getOrNull() ?: return null
        if (!target.path.startsWith(base.path + File.separator)) return null
        return target.takeIf { it.isFile }
    }
}
