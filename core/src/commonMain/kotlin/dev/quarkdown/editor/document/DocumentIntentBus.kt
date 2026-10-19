package dev.quarkdown.editor.document

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Canal de communication entre [dev.quarkdown.editor.android.MainActivity] et
 * [dev.quarkdown.editor.android.ui.editor.EditorViewModel] pour les intents VIEW/EDIT/SEND.
 *
 * - [intents] : URI de document (VIEW/EDIT). `replay = 1` pour le cold start.
 * - [sharedText] : texte partage via ACTION_SEND (pas d'URI).
 *
 * Le ViewModel appelle [reset] apres chaque collecte pour vider le replay
 * et eviter qu'une rotation ne re-emette la meme URI et ecrase les
 * modifications non sauvegardees.
 */
object DocumentIntentBus {
    private val _intents =
        MutableSharedFlow<String>(
            replay = 1,
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val intents: SharedFlow<String> = _intents.asSharedFlow()

    private val _sharedText =
        MutableSharedFlow<String>(
            replay = 1,
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val sharedText: SharedFlow<String> = _sharedText.asSharedFlow()

    /**
     * Nombre d'abonnés actifs à [intents] et [sharedText]. Sert aux tests à
     * synchroniser : ils attendent l'abonnement du ViewModel avant d'émettre,
     * sinon `reset()` d'un collecteur précédent vide le replay avant l'abonné.
     */
    val intentSubscriptionCount: StateFlow<Int> = _intents.subscriptionCount

    val sharedTextSubscriptionCount: StateFlow<Int> = _sharedText.subscriptionCount

    fun offer(uri: String) {
        _intents.tryEmit(uri)
    }

    fun offerSharedText(text: String) {
        _sharedText.tryEmit(text)
    }

    /** Vide les replays apres traitement par le ViewModel (anti-rotation). */
    fun reset() {
        _intents.resetReplayCache()
        _sharedText.resetReplayCache()
    }
}
