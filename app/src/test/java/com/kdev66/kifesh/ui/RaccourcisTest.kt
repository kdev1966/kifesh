package com.kdev66.kifesh.ui

import com.kdev66.kifesh.donnees.DepotFiches
import com.kdev66.kifesh.recherche.LecteurJdbc
import com.kdev66.kifesh.recherche.Recherche
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Raccourcis de l'accueil : chaque situation trouve des fiches, chaque démarche essentielle existe, sur la vraie base. */
class RaccourcisTest {

    companion object {
        private lateinit var connexion: Connection
        private lateinit var recherche: Recherche
        private lateinit var depot: DepotFiches

        @BeforeClass @JvmStatic
        fun ouvrir() {
            val chemin = System.getProperty("kifesh.db") ?: error("propriété kifesh.db absente")
            check(File(chemin).exists()) { "$chemin absent : lancer le seeder (kifesh-seeder) d'abord" }
            connexion = DriverManager.getConnection("jdbc:sqlite:file:$chemin?mode=ro")
            val lecteur = LecteurJdbc(connexion)
            recherche = Recherche(lecteur)
            depot = DepotFiches(lecteur)
        }

        @AfterClass @JvmStatic
        fun fermer() = connexion.close()
    }

    @Test
    fun `chaque situation trouve des fiches`() {
        Raccourcis.situations.forEach { s ->
            val r = recherche.chercher(s.requete, null, null)
            assertTrue("aucune fiche pour la situation ${s.cle} (« ${s.requete} »)", r.candidats.isNotEmpty())
        }
    }

    @Test
    fun `chaque démarche essentielle est dans la base avec des pièces`() {
        Raccourcis.essentielles.forEach { id ->
            val fiche = depot.fiche(id)
            assertNotNull("fiche $id absente", fiche)
            assertTrue("$id sans pièces", resume(fiche!!.sectionsAr).pieces > 0)
        }
    }

    @Test
    fun `les aperçus portent le ministère en français, et la pastille suit la langue`() {
        val apercus = depot.apercus(Raccourcis.essentielles)
        assertEquals(Raccourcis.essentielles.size, apercus.size)
        apercus.values.forEach { a ->
            assertNotNull("${a.id} sans ministère en français", a.ministereFr)
            assertEquals(a.ministereFr, ministere(a, LangueApp.FR))
            assertEquals(a.ministereAr, ministere(a, LangueApp.AR))
        }
        // Fiche Dalil trouvée en ligne : seulement l'arabe, gardé en français aussi.
        val enLigne = apercus.values.first().copy(ministereFr = null)
        assertEquals(enLigne.ministereAr, ministere(enLigne, LangueApp.FR))
    }

    @Test
    fun `le délai court garde le premier nombre et son unité`() {
        assertEquals("15 يوما", delaiCourt("في أجل 15 يوما من تاريخ الإيداع"))
        assertEquals("8 jours", delaiCourt("Sous 8 jours ouvrables"))
        assertNull(delaiCourt("فوري"))
        assertNull(delaiCourt(""))
    }
}
