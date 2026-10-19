package dev.quarkdown.editor.desktop

import com.quarkdown.core.context.MutableContext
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
 * Compile in-process une source Quarkdown (`.qd`) en HTML sur desktop.
 *
 * Contrepartie de `dev.quarkdown.editor.android.compiler.QdCompiler` : le pipeline est identique,
 * seule la préparation du runtime HTML diffère — là où l'APK extrait des assets, ici Gradle
 * a déjà synchronisé le bundle de `quarkdown-html` dans le répertoire [installLibDir]
 * (tâche `syncHtmlRuntime`, chemin passé par la propriété `quarkdown.installLib`).
 */
class QdCompiler(
    /**
     * Dossier servant de base à la résolution des chemins relatifs (`.include`, images…).
     */
    private val workingDirectory: File,
    /** Racine d'installation Quarkdown, déduite par défaut de l'emplacement du jar. */
    private val installLibDir: File = resolveInstallLibDir(),
) {
    private val installLayout = InstallLayout(InstallLayoutDirectory(installLibDir.toFsEntry()))

    suspend fun compileToHtml(
        source: String,
        outDir: File,
    ): File =
        withContext(Dispatchers.IO) {
            try {
                ensureRuntimeReady()
                currentCoroutineContext().ensureActive()

                workingDirectory.mkdirs()
                outDir.mkdirs()
                val pipeline = buildPipeline()

                currentCoroutineContext().ensureActive()
                val resource =
                    pipeline.execute(source)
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

        val options =
            PipelineOptions(
                resourceName = OUTPUT_RESOURCE_NAME,
                fileSystem = DiskFileSystem(workingDirectory),
                enableMediaStorage = true,
                isPreview = true,
                mediaStorageOptionsOverrides = ReadOnlyMediaStorageOptions(),
            )

        return Pipeline(
            context =
                MutableContext(
                    flavor = QuarkdownFlavor,
                    loadableLibraries = emptySet(),
                ),
            options = options,
            libraries = LibraryExporter.exportAll(Stdlib),
            renderer = renderer,
        )
    }

    private fun ensureRuntimeReady() {
        if (!File(installLibDir, "html").isDirectory) {
            throw QdCompilationException(
                "Runtime HTML absent : $installLibDir/html. " +
                    "Lance l'application via ./gradlew :desktop:run (tache syncHtmlRuntime).",
            )
        }
    }

    private fun describe(error: Throwable): String =
        when (error) {
            is FunctionCallRuntimeException -> describe(error.cause ?: error)
            is PipelineException -> "Erreur Quarkdown : ${detail(error)}"
            is NoClassDefFoundError ->
                "Fonction indisponible : " +
                    (error.message?.replace('/', '.') ?: "classe inconnue")
            is ExceptionInInitializerError ->
                "Fonction indisponible : ${error.cause?.message ?: error.message}"
            is LinkageError -> "Fonction indisponible : ${detail(error)}"
            is StackOverflowError -> "Document trop imbriqué : réduisez la profondeur des fonctions."
            is OutOfMemoryError -> "Mémoire insuffisante pour compiler ce document."
            else -> "Échec de la compilation : ${detail(error)}"
        }

    private fun detail(error: Throwable): String = error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName

    companion object {
        private const val OUTPUT_RESOURCE_NAME = "preview"
        private const val OUTPUT_HTML_NAME = "index.html"

        /**
         * Racine d'installation, cherchée dans cet ordre : propriété `quarkdown.installLib`,
         * bundle à côté du jar courant (`<build>/install/lib`, ce que produit `syncHtmlRuntime`),
         * chemins usuels relatifs au répertoire de travail, enfin `~/.quarkdown/install/lib`.
         */
        private fun resolveInstallLibDir(): File {
            System.getProperty("quarkdown.installLib")?.let { return File(it) }

            val location =
                runCatching {
                    QdCompiler::class.java.protectionDomain
                        ?.codeSource
                        ?.location
                        ?.let { File(it.toURI()) }
                }.getOrNull()
            val jarBased =
                location
                    ?.parentFile
                    ?.parentFile
                    ?.resolve("install")
                    ?.resolve("lib")
            val home = File(System.getProperty("user.home") ?: ".", ".quarkdown/install/lib")
            val candidates =
                listOfNotNull(
                    jarBased,
                    File("build/install/lib"),
                    File("desktop/build/install/lib"),
                    home,
                )
            return candidates.firstOrNull { File(it, "html").isDirectory } ?: jarBased ?: home
        }

        init {
            // log4j-api fonctionne seul (SimpleLogger) : on évite son avertissement de statut.
            System.setProperty("log4j2.StatusLogger.level", "OFF")
        }
    }
}
