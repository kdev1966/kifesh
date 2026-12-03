package com.kdev66.kifesh.donnees

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Format des dossiers gardés dans les préférences. */
class DossiersTest {

    @Test
    fun `un dossier encodé se relit à l'identique`() {
        val d = Dossier("interieur:01-4", setOf(3, 0, 2), 4, 1_764_720_000)
        val texte = Dossiers.encoder(d)
        assertEquals("0,2,3|4|1764720000", texte)
        assertEquals(d, Dossiers.decoder(d.id, texte))
        assertEquals(0.75f, d.fraction)
    }

    @Test
    fun `un texte abîmé ne donne pas de dossier`() {
        assertNull(Dossiers.decoder("x", "0,1|4"))
        assertNull(Dossiers.decoder("x", "0,1|quatre|12"))
        assertEquals(emptySet<Int>(), Dossiers.decoder("x", "|4|12")!!.coches)
    }
}
