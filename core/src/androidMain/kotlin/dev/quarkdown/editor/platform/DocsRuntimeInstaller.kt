package dev.quarkdown.editor.platform

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Installe le catalogue de documentation stdlib depuis `qd-docs/` vers
 * `<racine>/docs/` (cf. [RuntimeInstaller]).
 *
 * `com.quarkdown.lsp.QuarkdownLanguageServer` lit `<quarkdownDirectory>/docs`
 * pour construire son catalogue de fonctions (completions + hover) : le
 * dossier doit donc exister avant toute création du serveur.
 *
 * Extraction paresseuse au premier lancement, marquée par un fichier
 * `.extracted`.
 */
class DocsRuntimeInstaller(
    context: Context,
    /** Ressources et racines ; partagé avec l'appelant (même loader = même racine). */
    private val loader: AssetLoader = ContextAssetLoader(context),
) : RuntimeInstaller {
    override fun ensureInstalled(): File {
        val root = File(loader.runtimeInstallDir)
        val docs = File(root, "docs")
        val marker = File(root, MARKER)
        if (marker.isFile && docs.isDirectory) return root

        val startedAt = System.currentTimeMillis()
        if (docs.exists()) docs.deleteRecursively()
        docs.mkdirs()

        copyAssets(ASSET_DIR, docs)
        marker.writeText(System.currentTimeMillis().toString())
        Logger.i(TAG, "Docs LSP extraites dans $docs en ${System.currentTimeMillis() - startedAt} ms")
        return root
    }

    private fun copyAssets(
        assetPath: String,
        target: File,
    ) {
        val children = loader.list(assetPath)
        if (children.isEmpty()) {
            // `assetPath` désigne un fichier (une feuille de l'arborescence d'assets).
            if (assetPath == ASSET_DIR) return
            val outFile = File(target, assetPath.substringAfterLast('/'))
            outFile.parentFile?.mkdirs()
            loader.open(assetPath).use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
            return
        }

        for (child in children) {
            val childAsset = "$assetPath/$child"
            val childTarget = File(target, child)
            val grandChildren = loader.list(childAsset)
            if (grandChildren.isEmpty()) {
                childTarget.parentFile?.mkdirs()
                loader.open(childAsset).use { input ->
                    FileOutputStream(childTarget).use { output -> input.copyTo(output) }
                }
            } else {
                childTarget.mkdirs()
                copyAssets(childAsset, childTarget)
            }
        }
    }

    companion object {
        private const val TAG = "QdDocs"
        private const val ASSET_DIR = "qd-docs"
        private const val MARKER = ".extracted"
    }
}
