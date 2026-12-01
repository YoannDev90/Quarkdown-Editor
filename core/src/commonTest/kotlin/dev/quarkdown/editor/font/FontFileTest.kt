package dev.quarkdown.editor.font

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Tests du lecteur de table `name` : la police est construite à la main,
 * aucun fichier binaire n'est nécessaire au test.
 */
class FontFileTest : QuarkdownTest() {
    @Test
    fun `readMetadata - famille, style et nom postscript`() {
        val bytes =
            buildFont(
                mapOf(
                    1 to "Roboto",
                    2 to "Regular",
                    6 to "Roboto-Regular",
                ),
            )
        val metadata = FontFile.readMetadata(bytes)
        assertEquals("Roboto", metadata.familyName)
        assertEquals("Regular", metadata.styleName)
        assertEquals("Roboto-Regular", metadata.postScriptName)
        assertEquals("Roboto", metadata.displayName)
    }

    @Test
    fun `readMetadata - style non regular affiche la famille et le style`() {
        val bytes = buildFont(mapOf(1 to "Fira Code", 2 to "Bold"))
        assertEquals("Fira Code Bold", FontFile.readMetadata(bytes).displayName)
    }

    @Test
    fun `readMetadata - police sans table name`() {
        assertNull(FontFile.readMetadata(ByteArray(64)).familyName)
    }

    @Test
    fun `readMetadata - donnees trop courtes`() {
        assertNull(FontFile.readMetadata(ByteArray(4)).familyName)
        assertNull(FontFile.readMetadata(ByteArray(0)).familyName)
    }

    @Test
    fun `readMetadata - table name tronquee`() {
        val bytes = buildFont(mapOf(1 to "Roboto"))
        // On coupe dans la table `name` : plus rien ne doit être lu.
        val truncated = bytes.copyOf(bytes.size - 10)
        assertNull(FontFile.readMetadata(truncated).familyName)
    }

    @Test
    fun `readMetadata - longueur de table aberrante ne leve pas`() {
        val bytes = buildFont(mapOf(1 to "Roboto"))
        // Longueur de la table `name` déclarée = 0x7FFFFFFF (fichier minuscule).
        val aberrant = bytes.copyOf()
        val lengthOffset = 12 + 12
        aberrant[lengthOffset] = 0x7F
        aberrant[lengthOffset + 1] = 0xFF.toByte()
        aberrant[lengthOffset + 2] = 0xFF.toByte()
        aberrant[lengthOffset + 3] = 0xFF.toByte()
        assertNull(FontFile.readMetadata(aberrant).familyName)
    }

    @Test
    fun `readMetadata - lecture fichier sans charger tout le contenu`() {
        val bytes = buildFont(mapOf(1 to "Roboto", 2 to "Bold"))
        val file = File.createTempFile("font", ".ttf").apply { writeBytes(bytes) }
        try {
            val metadata = FontFile.readMetadata(file)
            assertEquals("Roboto", metadata.familyName)
            assertEquals("Bold", metadata.styleName)
        } finally {
            file.delete()
        }
    }

    /**
     * Construit une police SFNT minimale contenant une table `name`.
     *
     * @param entries name ID → texte (encodé en UTF-16BE, plateforme Windows).
     */
    private fun buildFont(entries: Map<Int, String>): ByteArray {
        val sorted = entries.entries.sortedBy { it.key }
        val recordCount = sorted.size
        val stringOffset = 6 + recordCount * 12

        val encoded = sorted.map { it.value.utf16BeBytes() }
        val records = ByteArray(recordCount * 12)
        var stringCursor = 0
        sorted.forEachIndexed { index, entry ->
            val bytes = encoded[index]
            val base = index * 12
            records[base] = 0x00
            records[base + 1] = 0x03 // platformID : Windows
            records[base + 2] = 0x00
            records[base + 3] = 0x01 // encodingID : Unicode BMP
            records[base + 4] = 0x04
            records[base + 5] = 0x09 // languageID : en-US
            records[base + 6] = (entry.key shr 8).toByte()
            records[base + 7] = entry.key.toByte()
            records[base + 8] = (bytes.size shr 8).toByte()
            records[base + 9] = bytes.size.toByte()
            records[base + 10] = (stringCursor shr 8).toByte()
            records[base + 11] = stringCursor.toByte()
            stringCursor += bytes.size
        }

        val nameTable =
            byteArrayOf(0x00, 0x00) + // format
                byteArrayOf((recordCount shr 8).toByte(), recordCount.toByte()) +
                byteArrayOf((stringOffset shr 8).toByte(), stringOffset.toByte()) +
                records +
                encoded.fold(ByteArray(0)) { acc, bytes -> acc + bytes }

        val header =
            byteArrayOf(0x00, 0x01, 0x00, 0x00) + // sfntVersion
                byteArrayOf(0x00, 0x01) + // numTables
                byteArrayOf(0x00, 0x10, 0x00, 0x00, 0x00, 0x00)
        val directory =
            byteArrayOf('n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'e'.code.toByte()) +
                byteArrayOf(0x00, 0x00, 0x00, 0x00) + // checkSum
                byteArrayOf(0x00, 0x00, 0x00, 0x1C) + // offset de la table = 28
                byteArrayOf(
                    (nameTable.size shr 24).toByte(),
                    (nameTable.size shr 16).toByte(),
                    (nameTable.size shr 8).toByte(),
                    nameTable.size.toByte(),
                ) // length
        return header + directory + nameTable
    }

    /** Encodage UTF-16BE d'une chaîne. */
    private fun String.utf16BeBytes(): ByteArray {
        val out = ByteArray(length * 2)
        forEachIndexed { index, char ->
            out[index * 2] = (char.code shr 8).toByte()
            out[index * 2 + 1] = char.code.toByte()
        }
        return out
    }
}
