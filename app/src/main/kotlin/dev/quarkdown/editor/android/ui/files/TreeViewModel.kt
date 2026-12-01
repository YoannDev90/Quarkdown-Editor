package dev.quarkdown.editor.android.ui.files

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.files.FileNames
import dev.quarkdown.editor.files.TreeCrumb
import dev.quarkdown.editor.files.TreeEntry
import dev.quarkdown.editor.files.TreeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Listing et navigation dans un arbre de fichiers.
 *
 * Deux racines coexistent :
 * - `content://` (« Ouvrir / Dossier… », sélecteur SAF) : `DocumentFile`
 *   fait le listing via `ContentResolver` ;
 * - `file://` (workspace interne `filesDir/documents`, inaccessible au
 *   sélecteur SAF car privé) : listing direct par `java.io.File`.
 *
 * La pile de répertoires conserve les handles retournés par le listing
 * ([SafDir] garde les `TreeDocumentFile`, [FsDir] les `File`), donc la
 * navigation (entrée, remontée, fil d'Ariane) ne re-liste jamais la racine.
 * Toutes les requêtes tournent sur [Dispatchers.IO].
 *
 * La navigation elle-même (entrée, remontée, fil d'Ariane, tri) vit dans
 * [TreeState], pur et testé sans Robolectric.
 */
class TreeViewModel(
    application: Application,
) : AndroidViewModel(application) {
    /** [AndroidViewModel.application] est privé : on garde la référence ici. */
    private val app: Application = application

    private val _state = MutableStateFlow<TreeState?>(null)
    val state: StateFlow<TreeState?> = _state.asStateFlow()

    /** Message transitoire (nom refusé, opération échouée) à afficher puis consommer. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Efface [message] après affichage. */
    fun consumeMessage() {
        _message.value = null
    }

    /** Handles des répertoires ouverts : [0] = racine, dernier = courant. */
    private val directoryStack = ArrayDeque<Dir>()

    /** Ouvre la racine [rootUri] de l'arbre et liste son contenu. */
    fun openRoot(rootUri: String) {
        directoryStack.clear()
        val fallbackName = rootUri.substringAfterLast('/')
        _state.value =
            TreeState(
                rootUri = rootUri,
                currentUri = rootUri,
                crumbs = listOf(TreeCrumb(rootUri, fallbackName)),
                loading = true,
            )
        viewModelScope.launch {
            val directory = withContext(Dispatchers.IO) { rootDir(rootUri) }
            if (directory == null || _state.value?.rootUri != rootUri) {
                _state.value = _state.value?.takeIf { it.rootUri == rootUri }?.copy(loading = false)
                return@launch
            }
            val name =
                withContext(Dispatchers.IO) { directory.displayName() }?.takeIf { it.isNotEmpty() } ?: fallbackName
            directoryStack.addLast(directory)
            _state.value =
                _state
                    .value
                    ?.takeIf { it.rootUri == rootUri }
                    ?.copy(crumbs = listOf(TreeCrumb(rootUri, name)))
            list(directory, rootUri)
        }
    }

    /** Descend dans le répertoire [entry] ; no-op si ce n'est pas un répertoire. */
    fun enter(entry: TreeEntry) {
        val next = _state.value?.enter(entry) ?: return
        val directory = directoryStack.lastOrNull()?.dirChild(entry) ?: return
        directoryStack.addLast(directory)
        _state.value = next
        list(directory, next.currentUri)
    }

    /** Remonte d'un niveau ; no-op si déjà à la racine. */
    fun up() {
        val next = _state.value?.up() ?: return
        if (directoryStack.size <= 1) return
        directoryStack.removeLast()
        _state.value = next
        list(directoryStack.last(), next.currentUri)
    }

    /** Bascule directement sur une étape du fil d'Ariane ; no-op si déjà là. */
    fun goToCrumb(index: Int) {
        val next = _state.value?.crumbTo(index) ?: return
        while (directoryStack.size > index + 1) directoryStack.removeLast()
        if (directoryStack.size != index + 1) return
        _state.value = next
        list(directoryStack.last(), next.currentUri)
    }

    /** Crée un fichier texte nommé [name] dans le répertoire courant. */
    fun createFile(name: String) {
        create(name, directory = false)
    }

    /** Crée un sous-répertoire nommé [name] dans le répertoire courant. */
    fun createDirectory(name: String) {
        create(name, directory = true)
    }

    private fun create(
        name: String,
        directory: Boolean,
    ) {
        val normalized = requireValidName(name) ?: return
        val parent = directoryStack.lastOrNull() ?: return
        val forUri = _state.value?.currentUri ?: return
        viewModelScope.launch {
            val created =
                withContext(Dispatchers.IO) {
                    if (directory) {
                        parent.createDirectory(normalized)
                    } else {
                        parent.createFile(normalized)
                    }
                }
            if (!created) _message.value = app.getString(R.string.tree_operation_failed)
            list(parent, forUri)
        }
    }

    /** Renomme [entry] en [newName] ; reliste le répertoire courant en cas de succès. */
    fun rename(
        entry: TreeEntry,
        newName: String,
    ) {
        val normalized = requireValidName(newName) ?: return
        val parent = directoryStack.lastOrNull() ?: return
        val forUri = _state.value?.currentUri ?: return
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) { parent.rename(entry, normalized) }
            if (!renamed) _message.value = app.getString(R.string.tree_operation_failed)
            list(parent, forUri)
        }
    }

    /** Supprime [entry] (fichier ou dossier vide) puis reliste le répertoire courant. */
    fun delete(entry: TreeEntry) {
        val parent = directoryStack.lastOrNull() ?: return
        val forUri = _state.value?.currentUri ?: return
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { parent.delete(entry) }
            if (!deleted) _message.value = app.getString(R.string.tree_operation_failed)
            list(parent, forUri)
        }
    }

    /** @return le nom normalisé, ou null (avec message) s'il est invalide. */
    private fun requireValidName(name: String): String? {
        val normalized = FileNames.normalize(name)
        if (!FileNames.isValid(normalized)) {
            _message.value = app.getString(R.string.tree_invalid_name)
            return null
        }
        return normalized
    }

    /** Liste [directory] ; le résultat n'est appliqué que si on y est toujours. */
    private fun list(
        directory: Dir,
        forUri: String,
    ) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { directory.list() }
            if (_state.value?.currentUri != forUri) return@launch
            _state.value = _state.value?.withEntries(entries)
        }
    }

    /** Racine de l'arbre : `file://` = disque interne, sinon arbre SAF. */
    private fun rootDir(rootUri: String): Dir? {
        val uri = Uri.parse(rootUri)
        return when (uri.scheme) {
            "file" -> uri.path?.let { File(it).takeIf(File::isDirectory)?.let(::FsDir) }
            else -> DocumentFile.fromTreeUri(app, uri)?.let(::SafDir)
        }
    }
}

/**
 * Répertoire navigable listé une fois puis conservé dans la pile.
 *
 * @property uri URI du répertoire (`content://` ou `file://`)
 */
private sealed interface Dir {
    val uri: String

    /** Nom affiché ; null si indéterminé (l'appelant garde le fallback). */
    fun displayName(): String?

    /** Liste les entrées du répertoire et indexe les sous-répertoires. */
    fun list(): List<TreeEntry>

    /** Handle du sous-répertoire [entry] ; null si inconnu ou fichier. */
    fun dirChild(entry: TreeEntry): Dir?

    /** Crée un fichier texte ; faux si le fournisseur refuse. */
    fun createFile(name: String): Boolean

    /** Crée un sous-répertoire ; faux si le fournisseur refuse. */
    fun createDirectory(name: String): Boolean

    /** Renomme [entry] ; faux si le fournisseur refuse. */
    fun rename(
        entry: TreeEntry,
        newName: String,
    ): Boolean

    /** Supprime [entry] ; faux si le fournisseur refuse. */
    fun delete(entry: TreeEntry): Boolean
}

/** Arbre SAF : handles `DocumentFile` du dernier listing, indexés par URI. */
private class SafDir(
    private val file: DocumentFile,
) : Dir {
    override val uri: String get() = file.uri.toString()

    private var childrenByUri: Map<String, DocumentFile> = emptyMap()

    override fun displayName(): String? = file.name

    override fun list(): List<TreeEntry> {
        val handles = HashMap<String, DocumentFile>()
        val entries = ArrayList<TreeEntry>()
        for (child in file.listFiles()) {
            val name = child.name ?: continue
            val childUri = child.uri.toString()
            handles[childUri] = child
            entries += TreeEntry(childUri, name, child.isDirectory, child.type)
        }
        childrenByUri = handles
        return entries
    }

    override fun dirChild(entry: TreeEntry): Dir? = childrenByUri[entry.uri]?.takeIf { it.isDirectory }?.let(::SafDir)

    override fun createFile(name: String): Boolean = file.createFile(mimeFor(name), name) != null

    override fun createDirectory(name: String): Boolean = file.createDirectory(name) != null

    override fun rename(
        entry: TreeEntry,
        newName: String,
    ): Boolean = childrenByUri[entry.uri]?.renameTo(newName) == true

    override fun delete(entry: TreeEntry): Boolean = childrenByUri[entry.uri]?.delete() == true

    /** MIME texte pour les extensions ouvertes par l'éditeur, binaire sinon. */
    private fun mimeFor(name: String): String =
        when (name.substringAfterLast('.', "").lowercase()) {
            "qd", "md", "markdown", "txt", "csv", "bib" -> "text/plain"
            else -> "application/octet-stream"
        }
}

/**
 * Dossier interne (`file://`) : listing `java.io.File`.
 *
 * Le mime est laissé nul : `TreeEntry.isTextualFile` tranche alors par
 * l'extension, ce qui convient au workspace embarqué (`.qd`, `.csv`…).
 */
private class FsDir(
    private val directory: File,
) : Dir {
    override val uri: String get() = Uri.fromFile(directory).toString()

    private var childrenByUri: Map<String, File> = emptyMap()

    override fun displayName(): String? = directory.name

    override fun list(): List<TreeEntry> {
        val handles = HashMap<String, File>()
        val entries = ArrayList<TreeEntry>()
        for (child in directory.listFiles().orEmpty()) {
            val childUri = Uri.fromFile(child).toString()
            handles[childUri] = child
            entries += TreeEntry(childUri, child.name, child.isDirectory, null)
        }
        childrenByUri = handles
        return entries
    }

    override fun dirChild(entry: TreeEntry): Dir? = childrenByUri[entry.uri]?.takeIf { it.isDirectory }?.let(::FsDir)

    override fun createFile(name: String): Boolean = runCatching { File(directory, name).createNewFile() }.getOrDefault(false)

    override fun createDirectory(name: String): Boolean = File(directory, name).mkdir()

    override fun rename(
        entry: TreeEntry,
        newName: String,
    ): Boolean = childrenByUri[entry.uri]?.renameTo(File(directory, newName)) == true

    override fun delete(entry: TreeEntry): Boolean = childrenByUri[entry.uri]?.delete() == true
}
