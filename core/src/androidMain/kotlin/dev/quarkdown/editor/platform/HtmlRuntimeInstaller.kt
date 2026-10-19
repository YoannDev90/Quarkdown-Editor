package dev.quarkdown.editor.platform

import android.content.Context
import java.io.File

/**
 * Extrait `html-runtime/{lib,script,theme}` vers `<racine>/lib/html/` si
 * nécessaire (premier lancement ou mise à jour de l'application), cf.
 * [RuntimeInstaller]. Extraction marquée par un fichier `.runtime`
 * horodaté du stamp de paquet de l'application.
 */
class HtmlRuntimeInstaller(
    context: Context,
    /** Ressources et racines ; partagé avec l'appelant (même loader = même racine). */
    private val loader: AssetLoader = ContextAssetLoader(context),
) : RuntimeInstaller {
    private val appContext = context.applicationContext

    override fun ensureInstalled(): File {
        val root = File(loader.runtimeInstallDir)
        val htmlResourcesDir = File(root, "lib/html")
        val stamp = runtimeStamp()
        val marker = File(root, ".runtime")
        if (marker.isFile && marker.readText() == stamp && htmlResourcesDir.isDirectory) return root

        if (htmlResourcesDir.exists()) htmlResourcesDir.deleteRecursively()
        htmlResourcesDir.mkdirs()
        for (child in ASSET_ROOT_CHILDREN) {
            copyAssetDirectory("$ASSET_ROOT/$child", File(htmlResourcesDir, child))
        }
        marker.parentFile?.mkdirs()
        marker.writeText(stamp)
        return root
    }

    private fun runtimeStamp(): String =
        runCatching {
            appContext.packageManager
                .getPackageInfo(appContext.packageName, 0)
                .lastUpdateTime
                .toString()
        }.getOrElse { "unknown" }

    private fun copyAssetDirectory(
        assetPath: String,
        target: File,
    ) {
        val children = loader.list(assetPath)
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            loader.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        for (child in children) {
            copyAssetDirectory("$assetPath/$child", File(target, child))
        }
    }

    companion object {
        private const val ASSET_ROOT = "html-runtime"
        private val ASSET_ROOT_CHILDREN = listOf("lib", "script", "theme")
    }
}
