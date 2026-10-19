package dev.quarkdown.editor.platform

/** Actuel desktop : console — `println` pour d/i/w, `System.err` pour e, pile via printStackTrace. */
actual object Logger {
    actual fun d(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        println(format(tag, message))
        throwable?.printStackTrace()
    }

    actual fun i(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        println(format(tag, message))
        throwable?.printStackTrace()
    }

    actual fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        println(format(tag, message))
        throwable?.printStackTrace()
    }

    actual fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        System.err.println(format(tag, message))
        throwable?.printStackTrace()
    }

    private fun format(
        tag: String,
        message: String,
    ): String = "$tag: $message"
}
