package dev.quarkdown.editor.document

import dev.quarkdown.editor.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests du format de session d'onglets. */
class TabSessionTest : QuarkdownTest() {
    @Test
    fun `aller-retour complet`() {
        val session =
            PersistedSession(
                activeIndex = 1,
                tabs =
                    listOf(
                        PersistedTab(
                            uri = "content://doc/a.qd",
                            name = "a.qd",
                            text = null,
                            selectionStart = 3,
                            selectionEnd = 7,
                        ),
                        PersistedTab(
                            uri = null,
                            name = "Sans titre",
                            text = "ligne 1\nligne 2\tavec tab",
                            selectionStart = 5,
                            selectionEnd = 5,
                        ),
                    ),
            )
        val decoded = decodeSession(encodeSession(session))
        assertEquals(session, decoded)
    }

    @Test
    fun `texte vide et null restent distincts`() {
        val empty = PersistedTab(null, "vide", "", 0, 0)
        val nulled = PersistedTab(null, "fichier", null, 0, 0)
        val decoded = decodeSession(encodeSession(PersistedSession(0, listOf(empty, nulled))))
        assertEquals("", decoded!!.tabs[0].text)
        assertNull(decoded.tabs[1].text)
    }

    @Test
    fun `unicode et emoji préservés`() {
        val tab = PersistedTab(null, "hé 🦋", "déjà vu", 0, 0)
        val decoded = decodeSession(encodeSession(PersistedSession(0, listOf(tab))))
        assertEquals("hé 🦋", decoded!!.tabs[0].name)
        assertEquals("déjà vu", decoded.tabs[0].text)
    }

    @Test
    fun `fallback démo marqué`() {
        val tab = PersistedTab(null, "document.qd", null, 0, 0, ownsFallback = true)
        assertTrue(decodeSession(encodeSession(PersistedSession(0, listOf(tab))))!!.tabs[0].ownsFallback)
    }

    @Test
    fun `en-tête inconnu - null`() {
        assertNull(decodeSession("AUTRE\n0\n"))
        assertNull(decodeSession(""))
    }

    @Test
    fun `ligne corrompue ignorée`() {
        val encoded = encodeSession(PersistedSession(0, listOf(PersistedTab(null, "ok", "x", 0, 1))))
        val corrupted = encoded + "trop\tpeu\n"
        val decoded = decodeSession(corrupted)
        assertEquals(1, decoded!!.tabs.size)
        assertEquals("ok", decoded.tabs[0].name)
    }
}
