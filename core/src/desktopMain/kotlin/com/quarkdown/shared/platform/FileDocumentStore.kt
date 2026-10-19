package com.quarkdown.shared.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

/**
 * [DocumentStore] basé sur le système de fichiers : les URIs sont des `file://…`
 * (les chemins nus sont acceptés par commodité, les autres schémas comme
 * `content://` sont rejetés). L'état courant reste en mémoire — la persistance
 * viendra avec le stockage de réglages de plateforme.
 */
class FileDocumentStore : DocumentStore {
    private val current = MutableStateFlow<String?>(null)

    override val currentUri: Flow<String?> = current

    override suspend fun readText(uri: String): String? =
        withContext(Dispatchers.IO) {
            fileOf(uri)?.takeIf(File::isFile)?.readText()
        }

    override suspend fun writeText(
        uri: String,
        content: String,
    ) = withContext(Dispatchers.IO) {
        val file =
            fileOf(uri)
                ?: throw IllegalArgumentException("URI non prise en charge : $uri")
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    override fun displayName(uri: String): String? = fileOf(uri)?.name

    override fun isWritable(uri: String): Boolean {
        val file = fileOf(uri) ?: return false
        return if (file.exists()) file.canWrite() else file.parentFile?.canWrite() == true
    }

    override suspend fun saveCurrent(
        uri: String?,
        name: String?,
    ) {
        current.value = uri
    }

    private fun fileOf(uri: String): File? =
        when {
            uri.startsWith("file:") -> runCatching { File(URI(uri)) }.getOrNull()
            uri.contains("://") -> null
            else -> File(uri)
        }
}
