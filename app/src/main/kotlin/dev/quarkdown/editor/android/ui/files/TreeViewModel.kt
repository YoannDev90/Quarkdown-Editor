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

/**
 * Listing et navigation dans un arbre SAF (« Ouvrir / Dossier… »).
 *
 * `DocumentFile.fromTreeUri(...).listFiles()` fait le listing ; la pile de
 * répertoires conserve les handles retournés par `listFiles()` (ce sont des
 * `TreeDocumentFile`, donc navigables sans relecture de la racine). Toutes les
 * requêtes `ContentResolver` tournent sur [Dispatchers.IO].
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
    private val directoryStack = ArrayDeque<DocumentFile>()

    /** Handles du dernier listing, indexés par URI (tap fichier/répertoire = aucun re-query). */
    private var childrenByUri: Map<String, DocumentFile> = emptyMap()

    /** Ouvre la racine [rootUri] de l'arbre et liste son contenu. */
    fun openRoot(rootUri: String) {
        directoryStack.clear()
        childrenByUri = emptyMap()
        val fallbackName = rootUri.substringAfterLast('/')
        _state.value =
            TreeState(
                rootUri = rootUri,
                currentUri = rootUri,
                crumbs = listOf(TreeCrumb(rootUri, fallbackName)),
                loading = true,
            )
        viewModelScope.launch {
            val directory =
                withContext(Dispatchers.IO) { DocumentFile.fromTreeUri(app, Uri.parse(rootUri)) }
            if (directory == null || _state.value?.rootUri != rootUri) {
                _state.value = _state.value?.takeIf { it.rootUri == rootUri }?.copy(loading = false)
                return@launch
            }
            val name =
                withContext(Dispatchers.IO) { directory.name }?.takeIf { it.isNotEmpty() } ?: fallbackName
            directoryStack.addLast(directory)
            _state.value =
                _state.value
                    ?.takeIf { it.rootUri == rootUri }
                    ?.copy(crumbs = listOf(TreeCrumb(rootUri, name)))
            list(directory, rootUri)
        }
    }

    /** Descend dans le répertoire [entry] ; no-op si ce n'est pas un répertoire. */
    fun enter(entry: TreeEntry) {
        val next = _state.value?.enter(entry) ?: return
        val directory = childrenByUri[entry.uri] ?: return
        directoryStack.addLast(directory)
        _state.value = next
        list(directory, next.currentUri)
    }

    /** Remonte d'un niveau ; no-op à la racine. */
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
        directory: DocumentFile,
        forUri: String,
    ) {
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    val handles = HashMap<String, DocumentFile>()
                    val entries = ArrayList<TreeEntry>()
                    for (file in directory.listFiles()) {
                        val name = file.name ?: continue
                        val uri = file.uri.toString()
                        handles[uri] = file
                        entries += TreeEntry(uri, name, file.isDirectory, file.type)
                    }
                    handles to entries
                }
            if (_state.value?.currentUri != forUri) return@launch
            childrenByUri = result.first
            _state.value = _state.value?.withEntries(result.second)
        }
    }
}
