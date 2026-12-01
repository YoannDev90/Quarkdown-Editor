package dev.quarkdown.editor.document

import kotlin.io.encoding.Base64

/** Version du format de session ; toute autre valeur est ignorée. */
const val SESSION_FORMAT_VERSION = "QUARKTABS1"

/**
 * Onglet sérialisé pour la restauration de session.
 *
 * @property text texte du brouillon ; `null` pour un onglet adossé à un fichier
 *   (il est relu depuis le disque) ou pour le fallback démo
 * @property ownsFallback seul onglet autorisé à écrire le document démo interne
 */
data class PersistedTab(
    val uri: String?,
    val name: String,
    val text: String?,
    val selectionStart: Int,
    val selectionEnd: Int,
    val ownsFallback: Boolean = false,
)

/** Liste d'onglets + index actif, telle qu'écrite au dernier passage. */
data class PersistedSession(
    val activeIndex: Int,
    val tabs: List<PersistedTab>,
)

/**
 * Sérialise [session] en texte tabulé. Chaque champ variable est encodé en
 * Base64 UTF-8 : le nom ou le texte peuvent contenir des tabulations ou des
 * sauts de ligne sans casser le format.
 */
fun encodeSession(session: PersistedSession): String =
    buildString {
        append(SESSION_FORMAT_VERSION).append('\n')
        append(session.activeIndex).append('\n')
        for (tab in session.tabs) {
            append(encodeField(tab.uri ?: "")).append('\t')
            append(encodeField(tab.name)).append('\t')
            append(tab.text?.let(::encodeField) ?: "-").append('\t')
            append(tab.selectionStart).append('\t')
            append(tab.selectionEnd).append('\t')
            append(if (tab.ownsFallback) '1' else '0').append('\n')
        }
    }

/**
 * Décode une session. Retourne `null` si l'en-tête est absent ou si aucune
 * ligne d'onglet n'est exploitable : l'appelant retombe alors sur le
 * comportement de démarrage historique.
 */
fun decodeSession(raw: String): PersistedSession? {
    val lines = raw.split('\n')
    if (lines.firstOrNull() != SESSION_FORMAT_VERSION) return null
    val activeIndex = lines.getOrNull(1)?.toIntOrNull() ?: return null
    val tabs = lines.drop(2).filter { it.isNotEmpty() }.mapNotNull(::decodeTab)
    if (tabs.isEmpty()) return null
    return PersistedSession(activeIndex, tabs)
}

private fun decodeTab(line: String): PersistedTab? {
    val fields = line.split('\t')
    if (fields.size != 6) return null
    val uri =
        if (fields[0].isEmpty()) {
            null
        } else {
            decodeField(fields[0])?.takeIf { it.isNotEmpty() } ?: return null
        }
    val name = decodeField(fields[1]) ?: return null
    val text = if (fields[2] == "-") null else decodeField(fields[2]) ?: return null
    val start = fields[3].toIntOrNull() ?: return null
    val end = fields[4].toIntOrNull() ?: return null
    val owns = fields[5] == "1"
    return PersistedTab(uri, name, text, start, end, owns)
}

private fun encodeField(value: String): String = Base64.Default.encode(value.encodeToByteArray())

private fun decodeField(value: String): String? = runCatching { Base64.Default.decode(value).decodeToString() }.getOrNull()
