package dev.quarkdown.editor.android.lsp

import android.content.Context
import dev.quarkdown.editor.platform.DocsRuntimeInstaller
import java.io.File

/**
 * Installe le catalogue de documentation stdlib (façade historique : la
 * logique vit dans [DocsRuntimeInstaller], cf. [dev.quarkdown.editor.platform.RuntimeInstaller]).
 *
 * Le dossier doit exister avant toute création de
 * [com.quarkdown.lsp.QuarkdownLanguageServer].
 */
object DocInstaller {
    @Synchronized
    fun install(context: Context): File = DocsRuntimeInstaller(context).ensureInstalled()
}
