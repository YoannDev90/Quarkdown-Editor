package dev.quarkdown.editor.android.document

import android.content.Context
import dev.quarkdown.editor.document.PersistedSession
import dev.quarkdown.editor.document.decodeSession
import dev.quarkdown.editor.document.encodeSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Persistance de la session d'onglets dans `filesDir/tab_session.txt`.
 *
 * Le fichier contient l'état des onglets (URI, brouillons, sélection) encodé
 * par [encodeSession]. Écriture atomique via fichier temporaire + renommage :
 * une coupure de process ne laisse jamais un fichier à moitié écrit. Un
 * [Mutex] sérialise les écritures, plusieurs sauvegardes pouvant se
 * chevaucher (changement d'onglet + autosave).
 */
class TabSessionStore(
    context: Context,
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()

    suspend fun load(): PersistedSession? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val raw = runCatching { file.readText() }.getOrNull() ?: return@withContext null
            decodeSession(raw)
        }

    suspend fun save(session: PersistedSession) {
        val encoded = encodeSession(session)
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val temp = File(file.parentFile, "$FILE_NAME.tmp")
                runCatching {
                    temp.writeText(encoded)
                    if (!temp.renameTo(file)) {
                        file.writeText(encoded)
                        temp.delete()
                    }
                }.onFailure { temp.delete() }
            }
        }
    }

    suspend fun clear() =
        mutex.withLock {
            withContext(Dispatchers.IO) { file.delete() }
        }

    private companion object {
        const val FILE_NAME = "tab_session.txt"
    }
}
