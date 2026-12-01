package dev.quarkdown.editor.android.font

import android.content.Context
import android.net.Uri
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.quarkdown.editor.font.FontFile
import dev.quarkdown.editor.platform.Logger
import java.io.File

private const val TAG = "FontRepo"

/**
 * Dépôt des polices installées par l'utilisateur.
 *
 * Les fichiers choisis (SAF) sont **copiés** dans `filesDir/fonts/` :
 * l'application garde ainsi la maîtrise de ce qu'elle charge et le document
 * reste valide même si le grant SAF est révoqué.
 *
 * Le dossier est la seule source de vérité : la liste des polices est le
 * contenu du dossier, rien n'est persisté à part.
 */
class FontRepository(
    context: Context,
) {
    private val appContext = context.applicationContext

    /** Dossier des polices installées. */
    val directory: File = File(appContext.filesDir, "fonts").apply { mkdirs() }

    /**
     * Police installée.
     *
     * @property id identifiant stable (nom du fichier dans le dépôt)
     * @property displayName nom de la famille, tel que déclaré par la police
     * @property file fichier source
     */
    data class InstalledFont(
        val id: String,
        val displayName: String,
        val file: File,
    )

    /**
     * Polices installées, triées par nom.
     *
     * Un fichier illisible (police corrompue) est ignoré plutôt que de
     * faire échouer l'écran des réglages.
     */
    fun installed(): List<InstalledFont> =
        directory
            .listFiles()
            .orEmpty()
            .filter { it.isFile }
            .mapNotNull { file ->
                runCatching {
                    InstalledFont(
                        id = file.name,
                        displayName = displayNameOf(file),
                        file = file,
                    )
                }.getOrNull()
            }.sortedBy { it.displayName.lowercase() }

    /**
     * Installe la police pointée par [uri] et renvoie l'entrée créée.
     *
     * Null si le contenu n'a pas pu être lu ou si ce n'est pas une police
     * exploitable.
     */
    fun install(uri: Uri): InstalledFont? {
        val target = uniqueTarget(uri)
        val copied =
            runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(COPY_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_FONT_BYTES) {
                                throw java.io.IOException("Police trop volumineuse (> $MAX_FONT_BYTES octets)")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                } ?: return null
                true
            }.getOrElse { error ->
                Logger.w(TAG, "Installation de la police échouée", error)
                target.delete()
                false
            }
        if (!copied) return null
        val font =
            runCatching {
                InstalledFont(target.name, displayNameOf(target), target)
            }.getOrElse { error ->
                Logger.w(TAG, "Police illisible, ignorée", error)
                target.delete()
                null
            }
        return font
    }

    /** Supprime la police [id] du dépôt. Vrai si le fichier a disparu. */
    fun delete(id: String): Boolean {
        val file = File(directory, id)
        // Un identifiant doit rester un nom de fichier simple : pas de traversée.
        if (file.parentFile?.canonicalFile != directory.canonicalFile) return false
        return !file.exists() || file.delete()
    }

    /**
     * Famille Compose de la police installée [font], ou null si le fichier a
     * disparu entre-temps.
     */
    fun fontFamily(font: InstalledFont): FontFamily? =
        font.file
            .takeIf { it.isFile }
            ?.let { FontFamily(Font(it, FontWeight.Normal)) }

    /** Police installée d'identifiant [id], ou null. */
    fun find(id: String?): InstalledFont? = id?.let { wanted -> installed().firstOrNull { it.id == wanted } }

    /**
     * Nom affiché de la police : famille et style lus dans la table `name`,
     * à défaut du nom de fichier.
     */
    private fun displayNameOf(file: File): String {
        val metadata = runCatching { FontFile.readMetadata(file) }.getOrNull()
        return metadata?.displayName ?: file.nameWithoutExtension
    }

    /**
     * Fichier cible de l'installation : le nom d'origine est conservé (il
     * identifie la police pour l'utilisateur), suffixé si déjà pris.
     */
    private fun uniqueTarget(uri: Uri): File {
        val original =
            uri.lastPathSegment
                .orEmpty()
                .substringAfterLast('/')
                .ifBlank { "police" }
        val sanitized = original.replace(UNSAFE_CHARS, "_")
        val extension = sanitized.substringAfterLast('.', "").lowercase()
        val stem = sanitized.substringBeforeLast('.', sanitized).ifBlank { "police" }
        val suffix = extension.takeIf { it in SUPPORTED_EXTENSIONS } ?: "ttf"
        var candidate = File(directory, "$stem.$suffix")
        var index = 2
        while (candidate.exists()) {
            candidate = File(directory, "$stem-$index.$suffix")
            index++
        }
        return candidate
    }

    companion object {
        /** Extensions de police acceptées (TrueType, OpenType, collections). */
        val SUPPORTED_EXTENSIONS = setOf("ttf", "otf", "ttc", "otc")

        /** Taille maximale d'une police importée (garde stockage/mémoire). */
        private const val MAX_FONT_BYTES = 64L * 1024 * 1024

        /** Taille du tampon de copie de l'import. */
        private const val COPY_BUFFER_SIZE = 64 * 1024

        /** Caractères remplacés dans le nom de fichier copié. */
        private val UNSAFE_CHARS = Regex("""[^A-Za-z0-9._-]""")
    }
}
