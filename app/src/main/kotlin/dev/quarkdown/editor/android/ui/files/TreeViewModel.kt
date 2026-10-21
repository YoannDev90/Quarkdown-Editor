package dev.quarkdown.editor.android.ui.files

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
            if (child.isDirectory) handles[childUri] = child
            entries += TreeEntry(childUri, child.name, child.isDirectory, null)
        }
        childrenByUri = handles
        return entries
    }

    override fun dirChild(entry: TreeEntry): Dir? = childrenByUri[entry.uri]?.let(::FsDir)
}
