package com.quarkdown.android.document

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Canal de communication entre [com.quarkdown.android.MainActivity] et
 * [com.quarkdown.android.ui.editor.EditorViewModel] pour les intents VIEW/EDIT/SEND.
 *
 * `MainActivity` appelle [offer] ; `EditorViewModel` collecte [intents] dans son `init`.
 * `replay = 1` garantit que l'URI emise avant que le ViewModel soit pret (cold start)
 * est rejouee a la premiere souscription.
 */
object DocumentIntentBus {
    private val _intents =
        MutableSharedFlow<String>(
            replay = 1,
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val intents: SharedFlow<String> = _intents.asSharedFlow()

    fun offer(uri: String) {
        _intents.tryEmit(uri)
    }
}
