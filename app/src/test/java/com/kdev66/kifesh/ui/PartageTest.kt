package com.kdev66.kifesh.ui

import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.Sections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class PartageTest {
    private val sections = Sections(
        documents = listOf("Extrait de naissance", "Deux photos\n- fond blanc"),
        lieu = "Poste de police ".repeat(40),
        delai = "15 jours",
        frais = "80 dinars",
    )
    private val fiche = Fiche(
        id = "interieur:02-1", source = "interieur", sourceUrl = "https://services.interieur.gov.tn/x.html",
        sources = emptyList(), serviceEnLigne = null, titreAr = "جواز السفر", titreFr = "Passeport", ministereAr = null,
        ministereFr = null, structureAr = null, audience = "tunisie", sectionsAr = sections, sectionsFr = sections,
        noteAr = null, noteFr = null, dateContenu = null, dateCollecte = 0,
    )

    @Test
    fun `le message reprend titre, pièces numérotées, délai, frais et lien`() {
        val t = Partage.texte(fiche, sections, francais = true)
        assertTrue(t, t.startsWith("📋 Passeport\n"))
        assertTrue(t, t.contains("1. Extrait de naissance\n2. Deux photos\n   - fond blanc"))
        assertTrue(t, t.contains("⏱ Délai : 15 jours") && t.contains("💰 Frais : 80 dinars"))
        assertTrue(t, t.contains("Texte officiel : https://services.interieur.gov.tn/x.html"))
        assertTrue("lieu coupé", t.lines().first { it.startsWith("📍") }.length < 320)
    }

    @Test
    fun `avec un dossier, les pièces prêtes sont cochées, et en arabe le titre arabe`() {
        val t = Partage.texte(fiche, sections, francais = false, coches = setOf(1))
        assertTrue(t, t.startsWith("📋 جواز السفر"))
        assertTrue(t, t.contains("⬜ Extrait de naissance") && t.contains("✅ Deux photos"))
    }

    @Test
    fun `le signalement désigne la fiche et s'encode en mailto`() {
        val (objet, corps) = Partage.signalement(fiche, "0.1.6", interfaceFr = true)
        assertEquals("Kifesh : erreur dans la fiche interieur:02-1", objet)
        assertTrue(corps, corps.contains("Source : https://services.interieur.gov.tn/x.html") && corps.contains("Version de Kifesh : 0.1.6"))
        val lien = Partage.lienCourriel(objet, corps)
        assertTrue(lien, lien.startsWith("mailto:${Partage.ADRESSE_SIGNALEMENT}?subject=Kifesh%20%3A"))
        assertFalse("pas de + pour les espaces", lien.contains("+"))
        assertEquals(corps, URLDecoder.decode(lien.substringAfter("&body="), Charsets.UTF_8))
    }
}
