package com.quarkdown.shared.editor

import com.quarkdown.shared.QuarkdownTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests du déclencheur de complétion (caractères `.`, `:`, `{`, `[`). */
class InsertedTriggerTest : QuarkdownTest() {
    @Test
    fun `point inséré déclenche la complétion`() {
        assertEquals('.', insertedTrigger("", "."))
    }

    @Test
    fun `deux-points inséré déclenche la complétion`() {
        assertEquals(':', insertedTrigger("fn", "fn:"))
    }

    @Test
    fun `accolade ouvrante insérée déclenche la complétion`() {
        assertEquals('{', insertedTrigger("set x ", "set x {"))
    }

    @Test
    fun `crochet ouvrant inséré déclenche la complétion`() {
        assertEquals('[', insertedTrigger("ref ", "ref ["))
    }

    @Test
    fun `point au milieu d'un mot déjà présent ne déclenche pas`() {
        // le texte ne fait que +1 caractère mais le point existait déjà avant
        assertNull(insertedTrigger(".titl", ".title"))
    }

    @Test
    fun `aucun autre caractère ne déclenche`() {
        assertNull(insertedTrigger("a", "ab"))
        assertNull(insertedTrigger("hello", "hello!"))
        assertNull(insertedTrigger("set x", "set x "))
    }

    @Test
    fun `insertion de plusieurs caractères n'est pas un déclencheur`() {
        assertNull(insertedTrigger("", "a.b"))
        assertNull(insertedTrigger("", "abc"))
    }

    @Test
    fun `remplacement d'un caractère n'est pas un déclencheur`() {
        // même longueur, préfixe différent
        assertNull(insertedTrigger("ax", "ab"))
    }

    @Test
    fun `suppression n'est pas un déclencheur`() {
        assertNull(insertedTrigger("abc", "ab"))
    }

    @Test
    fun `aucun déclencheur sans texte précédent`() {
        assertNull(insertedTrigger(null, "."))
    }
}
