package dev.quarkdown.editor.platform

import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BundleRuntimeInstallerTest {
    @Test
    fun `retourne la racine quand le bundle html est present`() {
        val root = Files.createTempDirectory("qd-bundle-${UUID.randomUUID()}").toFile()
        try {
            File(root, "lib/html").mkdirs()
            val installer = BundleRuntimeInstaller(DesktopAssetLoader(installRoot = root))

            assertEquals(root, installer.ensureInstalled())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `le bundle absent leve un message oriente gradle`() {
        val root = Files.createTempDirectory("qd-bundle-${UUID.randomUUID()}").toFile()
        try {
            val installer = BundleRuntimeInstaller(DesktopAssetLoader(installRoot = root))

            val error = assertFailsWith<IllegalStateException> { installer.ensureInstalled() }
            assertTrue(
                error.message.orEmpty().contains("syncHtmlRuntime"),
                "message attendu : ${error.message}",
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
