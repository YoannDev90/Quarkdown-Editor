package com.quarkdown.android.ui.files

/** Entrée d'un répertoire SAF affiché dans l'arbre. */
data class TreeEntry(
    val uri: String,
    val name: String,
    val isDirectory: Boolean,
    val type: String?,
)

/** Étape du fil d'Ariane (nom affiché + URI du répertoire). */
data class TreeCrumb(
    val uri: String,
    val name: String,
)

/**
 * Navigation dans l'arbre SAF — **logique pure**, sans dépendance Android
 * (listing, entrée, remontée et fil d'Ariane testés sans Robolectric).
 * L'appelant injecte les entrées via [withEntries].
 *
 * @property rootUri URI de l'arbre choisi au démarrage (« Dossier… »)
 * @property currentUri répertoire courant affiché
 * @property loading vrai pendant le listing du répertoire courant
 */
data class TreeState(
    val rootUri: String,
    val currentUri: String,
    val crumbs: List<TreeCrumb>,
    val entries: List<TreeEntry> = emptyList(),
    val loading: Boolean = true,
) {
    /** Descend dans un répertoire ; null si ce n'en est pas un. */
    fun enter(entry: TreeEntry): TreeState? {
        if (!entry.isDirectory || entry.uri == currentUri) return null
        return copy(
            currentUri = entry.uri,
            crumbs = crumbs + TreeCrumb(entry.uri, entry.name),
            entries = emptyList(),
            loading = true,
        )
    }

    /** Remonte d'un niveau ; null si on est déjà à la racine. */
    fun up(): TreeState? {
        if (crumbs.size <= 1) return null
        val parent = crumbs[crumbs.size - 2]
        return copy(
            currentUri = parent.uri,
            crumbs = crumbs.dropLast(1),
            entries = emptyList(),
            loading = true,
        )
    }

    /** Saute directement à l'étape [index] du fil d'Ariane ; null si déjà là. */
    fun crumbTo(index: Int): TreeState? {
        if (index !in crumbs.indices || index == crumbs.lastIndex) return null
        val target = crumbs[index]
        return copy(
            currentUri = target.uri,
            crumbs = crumbs.take(index + 1),
            entries = emptyList(),
            loading = true,
        )
    }

    /** Remplace les entrées par le résultat du listing (filtré puis trié). */
    fun withEntries(entries: List<TreeEntry>): TreeState = copy(entries = entries.forEditorListing(), loading = false)
}

/** Extensions ouvertes dans l'éditeur (le mime SAF est souvent inconnu). */
private val TEXT_EXTENSIONS =
    setOf(
        "qd",
        "md",
        "markdown",
        "txt",
        "csv",
        "bib",
        "tex",
        "json",
        "yaml",
        "yml",
        "ini",
        "conf",
        "cfg",
        "log",
        "kt",
        "kts",
        "gradle",
        "xml",
        "html",
        "css",
        "js",
        "ts",
        "sh",
        "properties",
        "toml",
    )

/** Mime et extensions clairement binaires : jamais affichés. */
private val BINARY_EXTENSIONS =
    setOf(
        "zip",
        "gz",
        "tgz",
        "tar",
        "7z",
        "rar",
        "pdf",
        "apk",
        "jar",
        "so",
        "dex",
        "bin",
        "db",
        "sqlite",
        "png",
        "jpg",
        "jpeg",
        "gif",
        "webp",
        "ico",
        "bmp",
        "mp3",
        "mp4",
        "mkv",
        "ogg",
        "wav",
        "avi",
        "mov",
        "woff",
        "woff2",
        "ttf",
        "otf",
        "class",
        "pyc",
    )

private val BINARY_MIMES =
    setOf(
        "application/pdf",
        "application/zip",
        "application/gzip",
        "application/x-tar",
        "application/x-7z-compressed",
        "application/x-rar-compressed",
        "application/vnd.android.package-archive",
    )

/**
 * Fichier ouvrable dans l'éditeur : mime textuel, mime applicatif non
 * identifié comme binaire, ou (fournisseur muet) extension familière.
 * Une erreur de lecture reste signalée à l'ouverture — ce filtre n'est
 * qu'une aide à la navigation.
 */
fun TreeEntry.isTextualFile(): Boolean {
    if (isDirectory) return true
    val mime = type
    if (mime != null && mime.isNotEmpty()) {
        if (mime.startsWith("text/")) return true
        if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/")) return false
        if (mime in BINARY_MIMES) return false
    }
    return name.substringAfterLast('.', "").lowercase() !in BINARY_EXTENSIONS
}

/** Listing pour l'éditeur : répertoires puis fichiers, ordre alphabétique. */
fun List<TreeEntry>.forEditorListing(): List<TreeEntry> =
    filter { it.isDirectory || it.isTextualFile() }
        .sortedWith(
            compareByDescending<TreeEntry> { it.isDirectory }
                .thenBy { it.name.lowercase() },
        )
