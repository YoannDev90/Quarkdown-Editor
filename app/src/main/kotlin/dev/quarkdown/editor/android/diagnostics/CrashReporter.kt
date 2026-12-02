package dev.quarkdown.editor.android.diagnostics

import android.content.Context
import android.os.Build
import dev.quarkdown.editor.android.BuildConfig
import dev.quarkdown.editor.platform.Logger
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal persistant et capture des plantages.
 *
 * `logcat` n'est pas accessible sans ordinateur : ce rapport écrit les
 * dernières entrées [Logger] dans `filesDir/diagnostics/session.log` et, en cas
 * d'exception non rattrapée, la pile complète dans `last_crash.txt`. L'app
 * propose ce fichier au démarrage suivant (copie dans le presse-papiers).
 *
 * Écriture synchrone et bornée : un plantage peut tuer le processus à tout
 * moment, un buffer différé perdrait la fin du journal.
 */
object CrashReporter {
    private const val DIR = "diagnostics"
    private const val CRASH_FILE = "last_crash.txt"
    private const val SESSION_FILE = "session.log"

    /** Taille maximale du journal de session (caractères, approximation). */
    private const val MAX_SESSION_CHARS = 48_000

    /** Taille maximale du rapport de plantage. */
    private const val MAX_CRASH_CHARS = 32_000

    /** Fin du journal reprise dans le rapport de plantage. */
    private const val CRASH_LOG_TAIL_CHARS = 6_000

    private val lock = Any()

    @Volatile
    private var directory: File? = null

    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Installe la capture ; sans effet si déjà installée. */
    fun install(context: Context) {
        if (directory != null) return
        val target = File(context.applicationContext.filesDir, DIR).apply { mkdirs() }
        directory = target
        Logger.setSink { level, tag, message, throwable -> log(level, tag, message, throwable) }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeCrash(target, thread, error) }
            previous?.uncaughtException(thread, error)
        }
        log('I', TAG, "session start, version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }

    /** Ajoute une entrée au journal persistant (appelé aussi par le sink [Logger]). */
    fun log(
        level: Char,
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val target = directory ?: return
        val line =
            buildString {
                append(timestamp())
                append(' ').append(level).append('/').append(tag).append(": ").append(message)
                throwable?.let { append('\n').append(stackOf(it)) }
                append('\n')
            }
        synchronized(lock) {
            runCatching {
                val file = File(target, SESSION_FILE)
                file.appendText(line)
                if (file.length() > MAX_SESSION_CHARS) {
                    file.writeText(file.readText().takeLast(MAX_SESSION_CHARS / 2))
                }
            }
        }
    }

    /** Trace une exception déjà rattrapée (elle ne tuera pas le processus). */
    fun record(
        error: Throwable,
        context: String,
    ) {
        log('E', TAG, "caught in $context", error)
    }

    /** Dernier rapport de plantage, ou null s'il n'y en a pas. */
    fun lastCrash(context: Context): String? =
        runCatching {
            val file = File(File(context.applicationContext.filesDir, DIR), CRASH_FILE)
            file.takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
        }.getOrNull()

    /** Supprime le rapport affiché (l'utilisateur l'a copié ou ignoré). */
    fun clearCrash(context: Context) {
        runCatching { File(File(context.applicationContext.filesDir, DIR), CRASH_FILE).delete() }
    }

    private fun writeCrash(
        target: File,
        thread: Thread,
        error: Throwable,
    ) {
        val report =
            buildString {
                appendLine("Quarkdown Editor crash report")
                appendLine("time: ${timestamp()}")
                appendLine("thread: ${thread.name} (id ${thread.id})")
                appendLine(
                    "device: ${Build.MANUFACTURER} ${Build.MODEL}, " +
                        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                )
                appendLine("app: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine()
                appendLine(stackOf(error))
                appendLine()
                appendLine("--- last log lines ---")
                append(sessionTail(target))
            }.takeLast(MAX_CRASH_CHARS)
        synchronized(lock) {
            runCatching { File(target, CRASH_FILE).writeText(report) }
        }
    }

    private fun sessionTail(target: File): String =
        runCatching { File(target, SESSION_FILE).readText().takeLast(CRASH_LOG_TAIL_CHARS) }
            .getOrDefault("")

    private fun stackOf(error: Throwable): String =
        StringWriter().also { writer -> PrintWriter(writer).use { error.printStackTrace(it) } }.toString()

    private fun timestamp(): String = timestampFormat.format(Date())

    private const val TAG = "CrashReporter"
}
