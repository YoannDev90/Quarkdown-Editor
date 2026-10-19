package dev.quarkdown.editor.platform

/**
 * Journalisation partagée : `android.util.Log` sur Android, sortie console sur desktop.
 *
 * Les messages arrivent déjà formatés par l'appelant (templates Kotlin),
 * d'où l'absence de varargs. [throwable] est tracé en pile (logcat / stderr).
 */
expect object Logger {
    fun d(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )

    fun i(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )

    fun w(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )

    fun e(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    )
}
