package dev.quarkdown.editor.platform

import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Accès aux ressources embarquées et aux racines de travail, plateforme-neutre.
 *
 * Android : `ContextAssetLoader` (`context.assets` + `filesDir`, dans le module
 * applicatif) ; desktop : `DesktopAssetLoader` (classpath + `~/.quarkdown`).
 */
interface AssetLoader {
    /**
     * Liste les entrées d'un dossier de ressources, triées ;
     * vide si le chemin est inconnu.
     */
    fun list(path: String): List<String>

    /**
     * Ouvre une ressource.
     *
     * @throws FileNotFoundException si la ressource est absente.
     */
    fun open(path: String): InputStream

    /** Racine des documents (`filesDir/documents` | `~/.quarkdown/documents`). */
    val workingDirectory: String

    /**
     * RACINE d'installation Quarkdown (`filesDir/quarkdown-install` |
     * `…/install`). Les installateurs y dérivent `lib/`, `docs/`, etc.
     */
    val runtimeInstallDir: String
}
