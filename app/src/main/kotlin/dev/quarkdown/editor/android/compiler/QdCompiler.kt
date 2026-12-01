package dev.quarkdown.editor.android.compiler

import android.content.Context
import com.quarkdown.core.filesystem.DiskFileSystem
import com.quarkdown.core.filesystem.toFsEntry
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
import dev.quarkdown.editor.android.R
import dev.quarkdown.editor.platform.ContextAssetLoader
import dev.quarkdown.editor.platform.HtmlRuntimeInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import com.quarkdown.core.context.Context as QdContext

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

    private val assetLoader = ContextAssetLoader(appContext)

    /** Racine d'installation Quarkdown, ex. `filesDir/quarkdown-install/lib`. */
    private val installLibDir = File(assetLoader.runtimeInstallDir, "lib")

    /** Extrait `<install>/lib/html` depuis les assets au premier appel. */
    private val htmlRuntime = HtmlRuntimeInstaller(appContext, assetLoader)

    private val installLayout = InstallLayout(InstallLayoutDirectory(installLibDir.toFsEntry()))

    suspend fun compileToHtml(
        source: String,
        outDir: File,
    ): File =
        withContext(Dispatchers.IO) {
            try {
                htmlRuntime.ensureInstalled()
                currentCoroutineContext().ensureActive()

                outDir.mkdirs()
                val pipeline = buildPipeline()

                currentCoroutineContext().ensureActive()
                val resource =
                    pipeline.execute(source)
                        ?: throw QdCompilationException(appContext.getString(R.string.compile_no_content))

                currentCoroutineContext().ensureActive()
                val groupDir = resource.saveTo(outDir)
                val html = File(groupDir, OUTPUT_HTML_NAME)
                if (!html.isFile) {
                    throw QdCompilationException(
                        appContext.getString(R.string.compile_html_missing, OUTPUT_HTML_NAME),
                    )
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

        val options =
            PipelineOptions(
                // Détermine le dossier de sortie : `<outDir>/<resourceName>/index.html`.
                resourceName = OUTPUT_RESOURCE_NAME,
                fileSystem = DiskFileSystem(workingDirectory),
                enableMediaStorage = true,
                // Active le liage symbolique des dépendances (thèmes, librairies tiers)
                // au lieu d'une copie complète à chaque compilation.
                isPreview = true,
                mediaStorageOptionsOverrides = ReadOnlyMediaStorageOptions(),
            )

        return Pipeline(
            context =
                com.quarkdown.core.context.MutableContext(
                    flavor = QuarkdownFlavor,
                    loadableLibraries = emptySet(),
                ),
            options = options,
            libraries = LibraryExporter.exportAll(Stdlib),
            renderer = renderer,
        )
    }

    private fun describe(error: Throwable): String =
        when (error) {
            is FunctionCallRuntimeException -> describe(error.cause ?: error)
            is PipelineException -> appContext.getString(R.string.compile_quarkdown_error, detail(error))
            is NoClassDefFoundError ->
                appContext.getString(
                    R.string.compile_unavailable,
                    error.message?.replace('/', '.') ?: error::class.java.simpleName,
                )
            is ExceptionInInitializerError ->
                appContext.getString(
                    R.string.compile_unavailable,
                    error.cause?.message ?: error.message,
                )
            is LinkageError -> appContext.getString(R.string.compile_unavailable, detail(error))
            is StackOverflowError -> appContext.getString(R.string.compile_too_nested)
            is OutOfMemoryError -> appContext.getString(R.string.compile_out_of_memory)
            else -> appContext.getString(R.string.compile_failed, detail(error))
        }

    private fun detail(error: Throwable): String = error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName

    companion object {
        private const val OUTPUT_RESOURCE_NAME = "preview"
        private const val OUTPUT_HTML_NAME = "index.html"

        init {
            // log4j-api fonctionne seul (SimpleLogger) : on évite son avertissement de statut.
            System.setProperty("log4j2.StatusLogger.level", "OFF")
        }
    }
}
