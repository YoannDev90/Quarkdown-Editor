package dev.quarkdown.editor.platform

import android.content.Context
import java.io.File
import java.io.InputStream

/**
 * [AssetLoader] Android : assets de l'APK (`context.assets`) et racines sous
 * `filesDir` (`documents/`, `quarkdown-install/`).
 *
 * @param context contexte quelconque ; c'est l'application context qui est
 * retenue, pour ne jamais retenir une Activity.
 */
class ContextAssetLoader(
    context: Context,
) : AssetLoader {
    private val appContext = context.applicationContext

    override val workingDirectory: String = File(appContext.filesDir, "documents").path

    override val runtimeInstallDir: String = File(appContext.filesDir, "quarkdown-install").path

    override fun list(path: String): List<String> =
        appContext.assets
            .list(path)
            .orEmpty()
            .sorted()

    override fun open(path: String): InputStream = appContext.assets.open(path)
}
