package dev.quarkdown.editor.files

/**
 * Règles de validation des noms saisis dans l'arbre de fichiers.
 *
 * Le nom est validé avant tout appel au fournisseur SAF : un nom vide ou
 * contenant un séparateur produirait un `DocumentFile` inutilisable.
 */
object FileNames {
    /** Longueur maximale acceptée (limite des systèmes de fichiers usuels). */
    const val MAX_LENGTH = 255

    private val FORBIDDEN = charArrayOf('/', '\\', '\u0000')

    /** Normalise une saisie utilisateur (espaces de bord retirés). */
    fun normalize(name: String): String = name.trim()

    /** Vrai si [name] peut servir de nom de fichier ou de dossier. */
    fun isValid(name: String): Boolean {
        val normalized = normalize(name)
        return normalized.isNotEmpty() &&
            normalized.length <= MAX_LENGTH &&
            normalized != "." &&
            normalized != ".." &&
            normalized.none { it in FORBIDDEN }
    }
}
