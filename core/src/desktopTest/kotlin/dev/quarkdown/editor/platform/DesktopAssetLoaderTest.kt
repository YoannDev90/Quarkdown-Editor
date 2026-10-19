package dev.quarkdown.editor.platform

import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopAssetLoaderTest {
    private val loader = DesktopAssetLoader()

    @Test
    fun `open lit une ressource embarquee`() {
        loader.open("test-assets/a.txt").use { stream ->
            assertEquals("alpha", stream.readBytes().decodeToString().trim())
        }
    }

    @Test
    fun `open manquante leve file not found`() {
        assertFailsWith<FileNotFoundException> { loader.open("test-assets/inexistante.txt") }
    }

    @Test
    fun `list retourne les entrees triees`() {
        assertEquals(listOf("a.txt", "b.txt"), loader.list("test-assets"))
    }

    @Test
    fun `list dun dossier inconnu est vide`() {
        assertEquals(emptyList<String>(), loader.list("dossier/inconnu"))
    }

    @Test
    fun `working directory est la racine documents qd`() {
        assertTrue(
            loader.workingDirectory
                .endsWith("${File.separator}.quarkdown${File.separator}documents"),
            "attendu ~/.quarkdown/documents, obtenu ${loader.workingDirectory}",
        )
    }

    @Test
    fun `runtime install dir suit la propriete forcee`() {
        val property = "quarkdown.installLib"
        val previous = System.getProperty(property)
        try {
            val forced = Files.createTempDirectory("qd-install").toFile()
            System.setProperty(property, forced.absolutePath)

            assertEquals(forced.absolutePath, DesktopAssetLoader().runtimeInstallDir)
        } finally {
            if (previous == null) {
                System.clearProperty(property)
            } else {
                System.setProperty(property, previous)
            }
        }
    }

    @Test
    fun `runtime install dir accepte une injection`() {
        val root = Files.createTempDirectory("qd-install-${UUID.randomUUID()}").toFile()
        try {
            assertEquals(root.absolutePath, DesktopAssetLoader(installRoot = root).runtimeInstallDir)
        } finally {
            root.deleteRecursively()
        }
    }
}
