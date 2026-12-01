package dev.quarkdown.editor.font

import java.io.File
import java.io.RandomAccessFile

/**
 * Métadonnées d'une police TrueType/OpenType lues dans sa table `name`.
 *
 * @property familyName nom de la famille (name ID 1), null si illisible
 * @property styleName sous-famille (name ID 2) : « Regular », « Bold »…
 * @property postScriptName nom PostScript (name ID 6)
 */
data class FontMetadata(
    val familyName: String? = null,
    val styleName: String? = null,
    val postScriptName: String? = null,
) {
    /**
     * Libellé affichable : « Famille Style » si les deux sont connus, sinon
     * le nom de famille seul.
     */
    val displayName: String?
        get() {
            val family = familyName?.takeIf { it.isNotBlank() } ?: return null
            val style = styleName?.takeIf { it.isNotBlank() && !it.equals("Regular", ignoreCase = true) }
            return if (style == null) family else "$family $style"
        }
}

/**
 * Lecteur de la table `name` d'une police TrueType/OpenType.
 *
 * Format implémenté : SFNT (`sfntVersion` `0x00010000`, `true` ou `OTTO`),
 * table `name` version 0. Les chaînes sont décodées en UTF-16BE pour les
 * plateformes Unicode et Windows, en Latin-1 pour Macintosh.
 *
 * La lecture est **best-effort** : une police illisible ou sans table `name`
 * ne lève pas d'exception, elle donne des métadonnées vides.
 */
object FontFile {
    /** Identifiant SFNT de la table `name`. */
    private val NAME_TABLE_TAG = byteArrayOf('n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'e'.code.toByte())

    /** Longueur de l'en-tête d'une table SFNT (offset table + répertoire). */
    private const val SFNT_HEADER_SIZE = 12

    /** Longueur d'une entrée du répertoire de tables. */
    private const val SFNT_RECORD_SIZE = 16

    /** Longueur d'une entrée de la table `name`. */
    private const val NAME_RECORD_SIZE = 12

    /** name ID 1 : nom de la famille. */
    private const val NAME_ID_FAMILY = 1

    /** name ID 2 : sous-famille (style). */
    private const val NAME_ID_SUBFAMILY = 2

    /** name ID 6 : nom PostScript. */
    private const val NAME_ID_POSTSCRIPT = 6

    /** Taille maximale lue pour la table `name` (garde mémoire sur fichier aberrant). */
    private const val MAX_NAME_TABLE_BYTES = 1L * 1024 * 1024

    /**
     * Lit les métadonnées de la police [bytes].
     *
     * @return les métadonnées, vides si la police est illisible.
     */
    fun readMetadata(bytes: ByteArray): FontMetadata {
        val nameTable = findNameTable(bytes) ?: return FontMetadata()
        return readNameTable(bytes, nameTable)
    }

    /**
     * Lit les métadonnées de la police [file] **sans charger le fichier entier** :
     * seuls l'en-tête SFNT, le répertoire de tables et la table `name` (bornée à
     * [MAX_NAME_TABLE_BYTES]) sont lus. Une police illisible donne des
     * métadonnées vides, jamais d'exception.
     */
    fun readMetadata(file: File): FontMetadata {
        val length = runCatching { file.length() }.getOrElse { return FontMetadata() }
        if (length < SFNT_HEADER_SIZE) return FontMetadata()
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(SFNT_HEADER_SIZE)
                raf.readFully(header)
                val numTables = header.uShort(4)
                if (numTables <= 0) return FontMetadata()
                var offset = SFNT_HEADER_SIZE
                repeat(numTables) {
                    if (offset + SFNT_RECORD_SIZE > length) return FontMetadata()
                    val record = ByteArray(SFNT_RECORD_SIZE)
                    raf.seek(offset.toLong())
                    raf.readFully(record)
                    if (record.startsWithTag(0, NAME_TABLE_TAG)) {
                        val tableOffset = record.uInt(8)
                        val tableLength = record.uInt(12)
                        if (tableLength < 6 ||
                            tableLength > MAX_NAME_TABLE_BYTES ||
                            tableOffset + tableLength > length
                        ) {
                            return FontMetadata()
                        }
                        val nameTable = ByteArray(tableLength.toInt())
                        raf.seek(tableOffset)
                        raf.readFully(nameTable)
                        return readNameTable(nameTable, 0 to nameTable.size)
                    }
                    offset += SFNT_RECORD_SIZE
                }
                FontMetadata()
            }
        } catch (_: Exception) {
            FontMetadata()
        }
    }

    /** Offset et longueur de la table `name`, ou null si absente. */
    private fun findNameTable(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < SFNT_HEADER_SIZE) return null
        val numTables = bytes.uShort(4)
        if (numTables <= 0) return null
        var offset = SFNT_HEADER_SIZE
        repeat(numTables) {
            if (offset + SFNT_RECORD_SIZE > bytes.size) return null
            if (bytes.startsWithTag(offset, NAME_TABLE_TAG)) {
                val tableOffset = bytes.uInt(offset + 8)
                val tableLength = bytes.uInt(offset + 12)
                val size = bytes.size.toLong()
                if (tableLength < 6 ||
                    tableOffset > size ||
                    tableLength > size ||
                    tableOffset + tableLength > size ||
                    tableOffset + 6 > size
                ) {
                    return null
                }
                return tableOffset.toInt() to tableLength.toInt()
            }
            offset += SFNT_RECORD_SIZE
        }
        return null
    }

    /** Parcourt les enregistrements de la table `name` et retient les name ID utiles. */
    private fun readNameTable(
        bytes: ByteArray,
        table: Pair<Int, Int>,
    ): FontMetadata {
        val (tableOffset, tableLength) = table
        if (tableLength < 6) return FontMetadata()
        if (tableOffset < 0 || tableOffset + 6 > bytes.size || tableOffset.toLong() + tableLength > bytes.size.toLong()) {
            return FontMetadata()
        }
        val count = bytes.uShort(tableOffset + 2)
        val stringOffset = bytes.uShort(tableOffset + 4)

        var family: String? = null
        var style: String? = null
        var postScript: String? = null

        var record = tableOffset + 6
        repeat(count) {
            if (record + NAME_RECORD_SIZE > bytes.size ||
                record + NAME_RECORD_SIZE > tableOffset + tableLength
            ) {
                return@repeat
            }
            val platformId = bytes.uShort(record)
            val nameId = bytes.uShort(record + 6)
            val length = bytes.uShort(record + 8)
            val offset = bytes.uShort(record + 10)
            val start = tableOffset + stringOffset + offset
            if (length > 0 && start >= 0 && start.toLong() + length <= bytes.size.toLong()) {
                val value = decode(bytes, start, length, platformId).trim()
                if (value.isNotEmpty()) {
                    when (nameId) {
                        NAME_ID_FAMILY -> if (family == null) family = value
                        NAME_ID_SUBFAMILY -> if (style == null) style = value
                        NAME_ID_POSTSCRIPT -> if (postScript == null) postScript = value
                    }
                }
            }
            record += NAME_RECORD_SIZE
        }
        return FontMetadata(familyName = family, styleName = style, postScriptName = postScript)
    }

    /** Décode une chaîne de la table `name` selon la plateforme. */
    private fun decode(
        bytes: ByteArray,
        start: Int,
        length: Int,
        platformId: Int,
    ): String {
        val unicode = platformId == 0 || platformId == 3
        val chars = CharArray(length / 2)
        var i = 0
        var c = 0
        while (i + 1 < length && c < chars.size) {
            chars[c++] = (((bytes[start + i].toInt() and 0xFF) shl 8) or (bytes[start + i + 1].toInt() and 0xFF)).toChar()
            i += 2
        }
        if (unicode) return String(chars, 0, c)
        // Macintosh : Latin-1 (approximation suffisante pour les noms ASCII).
        val latin = CharArray(length)
        for (j in 0 until length) latin[j] = (bytes[start + j].toInt() and 0xFF).toChar()
        return String(latin)
    }

    /** Vrai si les octets à [offset] commencent par le tag [tag]. */
    private fun ByteArray.startsWithTag(
        offset: Int,
        tag: ByteArray,
    ): Boolean {
        if (offset < 0 || offset + tag.size > size) return false
        return tag.indices.all { this[offset + it] == tag[it] }
    }

    /** Lecture d'un entier court non signé, big-endian. */
    private fun ByteArray.uShort(offset: Int): Int = ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

    /** Lecture d'un entier long non signé, big-endian. */
    private fun ByteArray.uInt(offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (this[offset + i].toInt() and 0xFF).toLong()
        }
        return value
    }
}
