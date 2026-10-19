package dev.quarkdown.editor.android.lsp

import dev.quarkdown.editor.android.QuarkdownTest
import kotlinx.coroutines.runBlocking
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Tests du client LSP Android : diagnostics par URI + bannières de messages. */
@RunWith(RobolectricTestRunner::class)
class AndroidLanguageClientTest : QuarkdownTest() {
    private val client = AndroidLanguageClient()

    private fun diagnostic(message: String) = Diagnostic().apply { setMessage(message) }

    @Test
    fun `publishDiagnostics - regroupe par URI`() {
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///doc.qd", listOf(diagnostic("err1"))),
        )

        val byUri = client.diagnostics.value
        assertEquals(setOf("file:///doc.qd"), byUri.keys)
        assertEquals(listOf("err1"), byUri["file:///doc.qd"]?.map { it.message.left })
    }

    @Test
    fun `publishDiagnostics - plusieurs URIs coexistent`() {
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///a.qd", listOf(diagnostic("a"))),
        )
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///b.qd", listOf(diagnostic("b"))),
        )

        val byUri = client.diagnostics.value
        assertEquals(2, byUri.size)
        assertEquals("a", byUri["file:///a.qd"]?.single()?.message?.left)
        assertEquals("b", byUri["file:///b.qd"]?.single()?.message?.left)
    }

    @Test
    fun `publishDiagnostics - écrase les diagnostics d'une URI`() {
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///doc.qd", listOf(diagnostic("avant"))),
        )
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///doc.qd", listOf(diagnostic("après"))),
        )

        val list = client.diagnostics.value["file:///doc.qd"]
        assertEquals(listOf("après"), list?.map { it.message.left })
    }

    @Test
    fun `publishDiagnostics - liste vide efface les diagnostics`() {
        client.publishDiagnostics(
            PublishDiagnosticsParams("file:///doc.qd", listOf(diagnostic("err"))),
        )
        client.publishDiagnostics(PublishDiagnosticsParams("file:///doc.qd", emptyList()))

        assertEquals(emptyList<Diagnostic>(), client.diagnostics.value["file:///doc.qd"])
    }

    @Test
    fun `publishDiagnostics - sans URI est ignoré`() {
        // lsp4j 1.0 refuse null en constructeur et setter : le champ uri
        // reste null par défaut si on n'appelle jamais setUri.
        val params =
            PublishDiagnosticsParams().apply {
                diagnostics = listOf(diagnostic("x"))
            }
        client.publishDiagnostics(params)
        assertTrue(client.diagnostics.value.isEmpty())
    }

    @Test
    fun `notices - showMessage émet toujours un avis`() {
        val notices =
            collectNotices(1) {
                client.showMessage(MessageParams(MessageType.Info, "info message"))
            }
        assertEquals(listOf(LspNotice(MessageType.Info, "info message")), notices)
    }

    @Test
    fun `notices - logMessage de niveau Log ou Info n'est pas notifié`() {
        val notices =
            collectNotices(0) {
                client.logMessage(MessageParams(MessageType.Log, "log brut"))
                client.logMessage(MessageParams(MessageType.Info, "info log"))
            }
        assertTrue(notices.isEmpty())
    }

    @Test
    fun `notices - logMessage d'avertissement est notifié`() {
        val notices =
            collectNotices(1) {
                client.logMessage(MessageParams(MessageType.Warning, "attention"))
            }
        assertEquals(listOf(LspNotice(MessageType.Warning, "attention")), notices)
    }

    @Test
    fun `notices - logMessage d'erreur est notifié`() {
        val notices =
            collectNotices(1) {
                client.logMessage(MessageParams(MessageType.Error, "boom"))
            }
        assertEquals(listOf(LspNotice(MessageType.Error, "boom")), notices)
    }

    @Test
    fun `notices - message null est ignoré`() {
        // lsp4j 1.0 interdit null en constructeur/setter : le champ reste null
        // par défaut si on n'appelle jamais setMessage.
        val params = MessageParams().apply { type = MessageType.Info }
        val notices =
            collectNotices(0) {
                client.showMessage(params)
            }
        assertTrue(notices.isEmpty())
    }

    /** Collecte les avis émis pendant [block], en en attendant [expected] au maximum. */
    private fun collectNotices(
        expected: Int,
        block: () -> Unit,
    ): List<LspNotice> {
        val collected = java.util.Collections.synchronizedList(mutableListOf<LspNotice>())
        val done = CountDownLatch(expected)
        val collector =
            Thread {
                try {
                    runBlocking {
                        client.notices.collect {
                            collected.add(it)
                            done.countDown()
                        }
                    }
                } catch (_: InterruptedException) {
                    // fin du test
                }
            }.apply {
                isDaemon = true
                start()
            }
        // Laisse le collecteur s'abonner avant d'émettre (SharedFlow sans replay).
        Thread.sleep(100)
        block()
        if (expected > 0) done.await(5, TimeUnit.SECONDS) else Thread.sleep(200)
        collector.interrupt()
        collector.join(1000)
        return collected.toList()
    }
}
