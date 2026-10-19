package dev.quarkdown.editor.android.ui.files

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.quarkdown.editor.android.document.RecentEntry
import dev.quarkdown.editor.android.document.RecentStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Petit ViewModel pour la liste des fichiers recents. */
class RecentsViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val recentStore = RecentStore(application)

    val recents: StateFlow<List<RecentEntry>> =
        recentStore.recents
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun remove(entry: RecentEntry) {
        viewModelScope.launch {
            recentStore.remove(entry.uri)
        }
    }
}
