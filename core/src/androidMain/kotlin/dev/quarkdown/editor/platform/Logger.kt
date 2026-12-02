package dev.quarkdown.editor.platform

import android.util.Log

/**
 * Journalisation de l'application : `android.util.Log` (niveaux adb
 * identiques).
 *
 * Les messages arrivent déjà formatés par l'appelant (templates Kotlin),
 * d'où l'absence de varargs. [throwable] est tracé en pile (logcat).
 *
 * Un [sink] optionnel (installé par l'application) reçoit en plus chaque
 * entrée : il alimente le journal persistant du rapport de plantage.
 */
object Logger {
    /** Copie optionnelle des entrées, hors logcat. */
    private var sink: ((level: Char, tag: String, message: String, throwable: Throwable?) -> Unit)? = null

    /** Installe (ou retire avec `null`) la copie des entrées. */
    fun setSink(newSink: ((level: Char, tag: String, message: String, throwable: Throwable?) -> Unit)?) {
        sink = newSink
    }

    fun d(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.d(tag, message, throwable)
        sink?.invoke('D', tag, message, throwable)
    }

    fun i(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.i(tag, message, throwable)
        sink?.invoke('I', tag, message, throwable)
    }

    fun w(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.w(tag, message, throwable)
        sink?.invoke('W', tag, message, throwable)
    }

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.e(tag, message, throwable)
        sink?.invoke('E', tag, message, throwable)
    }
}
