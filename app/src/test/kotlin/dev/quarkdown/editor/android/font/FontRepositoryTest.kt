package dev.quarkdown.editor.android.font

import android.content.Context
import android.net.Uri
import dev.quarkdown.editor.android.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Tests du dépôt de polices : installation depuis une URI, listage, suppression.
 */
@RunWith(RobolectricTestRunner::class)
class FontRepositoryTest : QuarkdownTest() {
    private lateinit var repository: FontRepository

    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        repository = FontRepository(context)
        repository.directory.listFiles()?.forEach { it.delete() }
    }

    @Test
    fun `installed - vide au depart`() {
        assertTrue(repository.installed().isEmpty())
    }

    @Test
    fun `install - copie la police et l'expose`() {
        val uri = writeAsset("MaPolice.ttf", FONT_BYTES)
        val font = repository.install(uri)

        assertNotNull(font)
        assertEquals("MaPolice.ttf", font?.id)
        assertTrue(font?.file?.isFile == true)
        assertEquals(1, repository.installed().size)
    }

    @Test
    fun `install - deux polices de meme nom restent distinctes`() {
        val first = repository.install(writeAsset("Police.ttf", FONT_BYTES))
        val second = repository.install(writeAsset("Police.ttf", FONT_BYTES))

        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first?.id != second?.id)
        assertEquals(2, repository.installed().size)
    }

    @Test
    fun `delete - retire la police du depot`() {
        val font = repository.install(writeAsset("Police.ttf", FONT_BYTES))
        assertNotNull(font)

        assertTrue(repository.delete(font!!.id))
        assertTrue(repository.installed().isEmpty())
    }

    @Test
    fun `delete - identifiant avec traversee refuse`() {
        assertTrue(!repository.delete("../../evil.ttf"))
    }

    @Test
    fun `find - retrouve la police par identifiant`() {
        val font = repository.install(writeAsset("Police.ttf", FONT_BYTES))
        assertEquals(font?.id, repository.find(font?.id)?.id)
        assertNull(repository.find("absent.ttf"))
        assertNull(repository.find(null))
    }

    @Test
    fun `fontFamily - null si le fichier a disparu`() {
        val font = repository.install(writeAsset("Police.ttf", FONT_BYTES))
        assertNotNull(font)
        assertNotNull(repository.fontFamily(font!!))

        font.file.delete()
        assertNull(repository.fontFamily(font))
    }

    /** Écrit un contenu dans `cacheDir` et renvoie son URI `file://`. */
    private fun writeAsset(
        name: String,
        bytes: ByteArray,
    ): Uri {
        val file = File(context.cacheDir, name)
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }

    companion object {
        /** Police SFNT minimale contenant une table `name` (famille « Demo »). */
        private val FONT_BYTES: ByteArray =
            byteArrayOf(
                0x00,
                0x01,
                0x00,
                0x00, // sfntVersion
                0x00,
                0x01, // numTables
                0x00,
                0x10,
                0x00,
                0x00,
                0x00,
                0x00,
                'n'.code.toByte(),
                'a'.code.toByte(),
                'm'.code.toByte(),
                'e'.code.toByte(),
                0x00,
                0x00,
                0x00,
                0x00, // checkSum
                0x00,
                0x00,
                0x00,
                0x1C, // offset
                0x00,
                0x00,
                0x00,
                0x1C, // length
                // name table : format, count, stringOffset
                0x00,
                0x00,
                0x00,
                0x01,
                0x00,
                0x18,
                // record : platform 3, enc 1, lang 0x409, nameId 1, longueur, offset
                0x00,
                0x03,
                0x00,
                0x01,
                0x04,
                0x09,
                0x00,
                0x01,
                0x00,
                0x08,
                0x00,
                0x00,
                // « Demo » en UTF-16BE
                0x00,
                'D'.code.toByte(),
                0x00,
                'e'.code.toByte(),
                0x00,
                'm'.code.toByte(),
                0x00,
                'o'.code.toByte(),
            )
    }
}
