package dev.quarkdown.editor.platform

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * [AssetLoader] desktop : ressources sur le classpath et racines sous
 * `~/.quarkdown`.
 *
 * [runtimeInstallDir] est la RACINE d'installation ; l'ordre de résolution
 * reprend celui de l'ancien `QdCompiler.resolveInstallLibDir`, à la racine
 * près : propriété `quarkdown.installLib`, bundle à côté du jar courant
 * (`<build>/install`, ce que produit `syncHtmlRuntime`), chemins usuels
 * relatifs au répertoire de travail, enfin `~/.quarkdown/install` ; le premier
 * candidat disposant d'un `lib/html` gagne.
 *
 * [list] ne fonctionne que pour les ressources servies depuis des dossiers
 * (tests, exécution depuis `build/resources`) ; l'énumération dans un jar est
 * le rôle de `RuntimeInstaller`.
 */
class DesktopAssetLoader(
    private val classLoader: ClassLoader = DesktopAssetLoader::class.java.classLoader,
    /** Racine d'installation forcée (injection / tests), au-dessus de la résolution. */
    private val installRoot: File? = null,
) : AssetLoader {
    override val workingDirectory: String =
        File(System.getProperty("user.home") ?: ".", ".quarkdown/documents").absolutePath

    override val runtimeInstallDir: String = (installRoot ?: resolveInstallRoot()).absolutePath

    override fun list(path: String): List<String> {
        val url = classLoader.getResource(path.trimStart('/')) ?: return emptyList()
        return when (url.protocol) {
            "file" -> File(url.toURI()).list()?.sorted() ?: emptyList()
            else -> emptyList()
        }
    }

    override fun open(path: String): InputStream =
        classLoader
            .getResourceAsStream(path.trimStart('/'))
            ?: throw FileNotFoundException("Ressource absente : $path")

    private fun resolveInstallRoot(): File {
        System.getProperty(INSTALL_LIB_PROPERTY)?.let { return File(it) }

        val location =
            runCatching {
                DesktopAssetLoader::class.java.protectionDomain
                    ?.codeSource
                    ?.location
                    ?.let { File(it.toURI()) }
            }.getOrNull()
        val jarBased = location?.parentFile?.parentFile?.resolve("install")
        val home = File(System.getProperty("user.home") ?: ".", ".quarkdown/install")
        val candidates =
            listOfNotNull(
                jarBased,
                File("build/install"),
                File("desktop/build/install"),
                home,
            )
        return candidates.firstOrNull { File(it, "lib/html").isDirectory } ?: jarBased ?: home
    }

    companion object {
        /** Racine d'installation forcée (interprétée comme une racine, pas comme `lib/`). */
        private const val INSTALL_LIB_PROPERTY = "quarkdown.installLib"
    }
}
