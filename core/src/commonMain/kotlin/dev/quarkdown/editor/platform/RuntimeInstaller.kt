package dev.quarkdown.editor.platform

import java.io.File

/**
 * Installe — ou vérifie — un runtime Quarkdown de façon idempotente.
 *
 * Android : extraction des assets (`HtmlRuntimeInstaller`,
 * `DocsRuntimeInstaller`, module applicatif android). Desktop :
 * `BundleRuntimeInstaller`, contrôle du bundle synchronisé par Gradle.
 *
 * Chaque implémentation garantit son sous-arbre et renvoie la RACINE
 * d'installation, dont les compilateurs dérivent `lib/`, `docs/`, etc.
 */
interface RuntimeInstaller {
    /**
     * Garantit le runtime installé.
     *
     * @return la racine d'installation Quarkdown.
     * @throws IllegalStateException si le runtime ne peut pas être rendu prêt.
     */
    fun ensureInstalled(): File
}
