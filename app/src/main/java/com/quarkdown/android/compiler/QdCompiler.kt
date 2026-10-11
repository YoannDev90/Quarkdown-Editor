package com.quarkdown.android.compiler

import android.content.Context
import com.quarkdown.core.context.Context as QdContext
import com.quarkdown.core.flavor.RendererFactory
import com.quarkdown.core.flavor.quarkdown.QuarkdownFlavor
import com.quarkdown.core.function.error.FunctionCallRuntimeException
import com.quarkdown.core.function.library.LibraryExporter
import com.quarkdown.core.media.storage.options.ReadOnlyMediaStorageOptions
import com.quarkdown.core.pipeline.Pipeline
import com.quarkdown.core.pipeline.PipelineOptions
import com.quarkdown.core.pipeline.error.PipelineException
import com.quarkdown.core.pipeline.output.visitor.saveTo
import com.quarkdown.core.rendering.RenderingComponents
import com.quarkdown.installlayout.InstallLayout
import com.quarkdown.installlayout.InstallLayoutDirectory
import com.quarkdown.rendering.html.HtmlExportOptions
import com.quarkdown.rendering.html.extension.html
import com.quarkdown.stdlib.Stdlib
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Exception de compilation portant un message destiné à l'utilisateur.
 */
class QdCompilationException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Compile in-process une source Quarkdown (`.qd`) en HTML.
 *
 * Le pipeline Quarkdown tourne dans le processus de l'application : aucune exécution
 * externe. Les ressources runtime de rendu (thèmes, KaTeX, highlight.js…) sont extraites
 * depuis les assets de l'APK vers `filesDir` au premier lancement.
 */
class QdCompiler(
    context: Context,
    /**
     * Dossier servant de base à la résolution des chemins relatifs (`.include`, images…).
     * Pointe vers le dossier de documents de l'utilisateur.
     */
    private val workingDirectory: File = File(context.filesDir, "documents"),
) {

    private val appContext = context.applicationContext

    /** Racine d'installation Quarkdown, ex. `filesDir/quarkdown-install/lib`. */
    private val installLibDir = File(appContext.filesDir, "$INSTALL_DIR_NAME/lib")

    /** Sous-arbre HTML de l'installation : `<install>/lib/html`. */
    private val htmlResourcesDir = File(installLibDir, "html")

    private val installLayout = InstallLayout(InstallLayoutDirectory(installLibDir))

    suspend fun compileToHtml(source: String, outDir: File): File =
        withContext(Dispatchers.IO) {
            try {
                ensureRuntimeInstalled()
                currentCoroutineContext().ensureActive()

                outDir.mkdirs()
                val pipeline = buildPipeline()

                currentCoroutineContext().ensureActive()
                val resource = pipeline.execute(source)
                    ?: throw QdCompilationException("La compilation n'a produit aucun contenu.")

                currentCoroutineContext().ensureActive()
                val groupDir = resource.saveTo(outDir)
                val html = File(groupDir, OUTPUT_HTML_NAME)
                if (!html.isFile) {
                    throw QdCompilationException("Le fichier $OUTPUT_HTML_NAME n'a pas été généré.")
                }
                html
            } catch (e: CancellationException) {
                throw e
            } catch (e: QdCompilationException) {
                throw e
            } catch (e: Throwable) {
                throw QdCompilationException(describe(e), e)
            }
        }

    private fun buildPipeline(): Pipeline {
        val renderer: (RendererFactory, QdContext) -> RenderingComponents = { factory, ctx ->
            factory.html(ctx, HtmlExportOptions(installLayout.htmlResources))
        }

        val options = PipelineOptions(
            // Détermine le dossier de sortie : `<outDir>/<resourceName>/index.html`.
            resourceName = OUTPUT_RESOURCE_NAME,
            workingDirectory = workingDirectory,
            enableMediaStorage = true,
            // Active le liage symbolique des dépendances (thèmes, librairies tiers)
            // au lieu d'une copie complète à chaque compilation.
            isPreview = true,
            mediaStorageOptionsOverrides = ReadOnlyMediaStorageOptions(),
        )

        return Pipeline(
            context = com.quarkdown.core.context.MutableContext(
                flavor = QuarkdownFlavor,
                loadableLibraries = emptySet(),
            ),
            options = options,
            libraries = LibraryExporter.exportAll(Stdlib),
            renderer = renderer,
        )
    }

    /**
     * Extrait `assets/html-runtime/{lib,script,theme}` vers `filesDir/quarkdown-install/lib/html/`
     * si nécessaire (premier lancement ou mise à jour de l'application).
     */
    private fun ensureRuntimeInstalled() {
        val stamp = runtimeStamp()
        val marker = File(appContext.filesDir, "$INSTALL_DIR_NAME/.runtime")
        if (marker.isFile && marker.readText() == stamp && htmlResourcesDir.isDirectory) return

        if (htmlResourcesDir.exists()) htmlResourcesDir.deleteRecursively()
        htmlResourcesDir.mkdirs()
        for (child in ASSET_ROOT_CHILDREN) {
            copyAssetDirectory("$ASSET_ROOT/$child", File(htmlResourcesDir, child))
        }
        marker.parentFile?.mkdirs()
        marker.writeText(stamp)
    }

    private fun runtimeStamp(): String =
        runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime.toString()
        }.getOrElse { "unknown" }

    private fun copyAssetDirectory(assetPath: String, target: File) {
        val children = appContext.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            appContext.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) } }
            return
        }
        target.mkdirs()
        for (child in children) {
            copyAssetDirectory("$assetPath/$child", File(target, child))
        }
    }

    private fun describe(error: Throwable): String {
        // TEMP DEBUG
        var t: Throwable? = error
        while (t != null) {
            android.util.Log.e("QdDebug", "cause=${t::class.java.name} msg=${t.message}", t)
            if (t is java.util.regex.PatternSyntaxException) {
                android.util.Log.e(
                    "QdDebug",
                    "PATTERN len=${t.pattern?.length} idx=${t.index} desc=${t.description}",
                )
                val p = t.pattern ?: ""
                val i = t.index ?: 0
                android.util.Log.e(
                    "QdDebug",
                    "CTX: " + p.substring(maxOf(0, i - 200), minOf(p.length, i + 100)),
                )
            }
            t = t.cause
        }
        return when (error) {
        is FunctionCallRuntimeException -> describe(error.cause ?: error)
        is PipelineException -> "Erreur Quarkdown : ${detail(error)}"
        is NoClassDefFoundError -> "Fonction indisponible sur Android : " +
            (error.message?.replace('/', '.') ?: "classe inconnue")
        is ExceptionInInitializerError ->
            "Fonction indisponible sur Android : ${error.cause?.message ?: error.message}"
        is LinkageError -> "Fonction indisponible sur Android : ${detail(error)}"
        is StackOverflowError -> "Document trop imbriqué : réduisez la profondeur des fonctions."
        is OutOfMemoryError -> "Mémoire insuffisante pour compiler ce document."
        else -> "Échec de la compilation : ${detail(error)}"
        }
    }

    private fun detail(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName

    companion object {
        private const val INSTALL_DIR_NAME = "quarkdown-install"
        private const val ASSET_ROOT = "html-runtime"
        private val ASSET_ROOT_CHILDREN = listOf("lib", "script", "theme")
        private const val OUTPUT_RESOURCE_NAME = "preview"
        private const val OUTPUT_HTML_NAME = "index.html"

        init {
            // log4j-api fonctionne seul (SimpleLogger) : on évite son avertissement de statut.
            System.setProperty("log4j2.StatusLogger.level", "OFF")
        }
    }
}
