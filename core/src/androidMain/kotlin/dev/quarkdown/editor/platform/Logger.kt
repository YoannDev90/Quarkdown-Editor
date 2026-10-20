package dev.quarkdown.editor.platform

import android.util.Log

/**
 * Journalisation de l'application : `android.util.Log` (niveaux adb
 * identiques).
 *
 * Les messages arrivent déjà formatés par l'appelant (templates Kotlin),
 * d'où l'absence de varargs. [throwable] est tracé en pile (logcat).
 */
object Logger {
    fun d(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.d(tag, message, throwable)
    }

    fun i(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.i(tag, message, throwable)
    }

    fun w(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.w(tag, message, throwable)
    }

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        Log.e(tag, message, throwable)
    }
}
