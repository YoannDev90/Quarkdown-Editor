package dev.quarkdown.editor.platform

import java.io.File

/**
 * [RuntimeInstaller] desktop : contrôle le bundle `quarkdown-html` que la
 * tâche Gradle `syncHtmlRuntime` a déjà déposé dans `<racine>/lib/html`.
 *
 * Aucune extraction ici — l'extraction depuis le classpath appartient à la
 * distribution autonome ; tant que l'application tourne via Gradle, le bundle
 * est présent au lancement.
 */
class BundleRuntimeInstaller(
    private val assetLoader: AssetLoader = DesktopAssetLoader(),
) : RuntimeInstaller {
    override fun ensureInstalled(): File {
        val root = File(assetLoader.runtimeInstallDir)
        val html = File(root, "lib/html")
        if (!html.isDirectory) {
            throw IllegalStateException(
                "Runtime HTML absent : $html. " +
                    "Lance l'application via ./gradlew :desktop:run (tache syncHtmlRuntime).",
            )
        }
        return root
    }
}
