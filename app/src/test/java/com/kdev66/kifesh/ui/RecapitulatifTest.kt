package com.kdev66.kifesh.ui

import com.kdev66.kifesh.donnees.DepotFiches
import com.kdev66.kifesh.donnees.Sections
import com.kdev66.kifesh.recherche.LecteurJdbc
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** « La réponse en bref » : phrases modèles et faits repris tels quels, sur la vraie base. */
class RecapitulatifTest {

    companion object {
        private lateinit var connexion: Connection
        private lateinit var depot: DepotFiches
        private lateinit var lecteur: LecteurJdbc

        @BeforeClass @JvmStatic
        fun ouvrir() {
            val chemin = System.getProperty("kifesh.db") ?: error("propriété kifesh.db absente")
            check(File(chemin).exists()) { "$chemin absent : lancer le seeder (kifesh-seeder) d'abord" }
            connexion = DriverManager.getConnection("jdbc:sqlite:file:$chemin?mode=ro")
            lecteur = LecteurJdbc(connexion)
            depot = DepotFiches(lecteur)
        }

        @AfterClass @JvmStatic
        fun fermer() = connexion.close()
    }

    @Test
    fun `le passeport, en français et en darija`() {
        val fiche = depot.fiche("interieur:02-1")!!
        val fr = recapitulatif(fiche, LangueApp.FR)
        assertEquals("Il vous faut 8 pièces ; comptez environ 15 jours.", fr.phrase)
        assertEquals(8, fr.pieces)
        assertEquals(3, fr.premieresPieces.size)
        assertTrue(fr.lieu!!.startsWith("Poste de la police"))

        val ar = recapitulatif(fiche, LangueApp.AR)
        assertEquals("لازمك 8 وثائق، والمدة تقريبا 15 يوم.", ar.phrase)
    }

    @Test
    fun `les faits viennent de la fiche, tels quels`() {
        val fiche = depot.fiche("interieur:02-1")!!
        val r = recapitulatif(fiche, LangueApp.AR)
        r.premieresPieces.forEachIndexed { i, piece ->
            val source = fiche.sectionsAr.documents[i]
            assertTrue("pièce $i réécrite : $piece", source.trimStart('-', '–', '•', '*', ' ').startsWith(piece.removeSuffix(" …")))
        }
    }

    @Test
    fun `délais reconnus sans ambiguïté, les autres laissés de côté`() {
        assertEquals(Duree(15, Unite.JOUR), duree("خلال 15 يوما من تاريخ الإيداع"))
        assertEquals(Duree(1, Unite.JOUR), duree("يوم واحد"))
        assertEquals(Duree(0, Unite.IMMEDIAT), duree("حيني إثر استكمال جميع الوثائق"))
        assertEquals(Duree(3, Unite.MOIS), duree("3 أشهر"))
        assertEquals(Duree(8, Unite.JOUR), duree("Dans les 8 jours ouvrables"))
        assertNull(duree("غير محددة"))
        assertNull(duree("لا توجد"))
        assertNull(duree("لكل ادارة جهوية اجال خاصة بها"))
        assertNull(duree("20 دينارا"))
        assertNull(duree(""))
    }

    @Test
    fun `pluriels et durées écrits correctement`() {
        assertEquals("1 pièce", nombreDePieces(1, LangueApp.FR))
        assertEquals("وثيقة وحدة", nombreDePieces(1, LangueApp.AR))
        assertEquals("زوز وثائق", nombreDePieces(2, LangueApp.AR))
        assertEquals("12 وثيقة", nombreDePieces(12, LangueApp.AR))
        assertEquals("8 pièces", nombreDePieces(8, LangueApp.FR))
    }

    @Test
    fun `pièces prêtes accordées`() {
        assertEquals("0 pièce prête sur 8", piecesPretes(0, 8, LangueApp.FR))
        assertEquals("1 pièce prête sur 8", piecesPretes(1, 8, LangueApp.FR))
        assertEquals("3 pièces prêtes sur 8", piecesPretes(3, 8, LangueApp.FR))
        assertEquals("3 من 8 وثائق جاهزة", piecesPretes(3, 8, LangueApp.AR))
        assertEquals("3 من 12 وثيقة جاهزة", piecesPretes(3, 12, LangueApp.AR))
        assertEquals("1 من 1 وثيقة جاهزة", piecesPretes(1, 1, LangueApp.AR))
        assertEquals("1 jour", ecrire(Duree(1, Unite.JOUR), LangueApp.FR))
        assertEquals("3 mois", ecrire(Duree(3, Unite.MOIS), LangueApp.FR))
        assertEquals("يومين", ecrire(Duree(2, Unite.JOUR), LangueApp.AR))
        assertEquals("7 أيام", ecrire(Duree(7, Unite.JOUR), LangueApp.AR))
        assertEquals(
            "C'est immédiat. Vous pouvez aussi faire la démarche en ligne.",
            phrase(0, "immédiat", immediat = true, enLigne = true, langue = LangueApp.FR),
        )
        assertEquals("لازمك وثيقة وحدة.", phrase(1, null, immediat = false, enLigne = false, langue = LangueApp.AR))
        assertNull(phrase(0, null, immediat = false, enLigne = false, langue = LangueApp.FR))
    }

    @Test
    fun `une longue ligne est coupée sur un mot`() {
        val long = "مكتب " .repeat(40)
        val coupe = premiereLigne(long)!!
        assertTrue(coupe.endsWith(" …"))
        assertTrue(coupe.length <= 92)
        assertEquals("Ligne 1", premiereLigne("\n  Ligne 1\nLigne 2"))
        assertNull(premiereLigne("  \n "))
        assertEquals("نسخة من بطاقة التعريف الوطنية", premiereLigne("- نسخة من بطاقة التعريف الوطنية"))
    }

    @Test
    fun `la plupart des fiches reçoivent une phrase`() {
        val ids = lecteur.lignes("SELECT id FROM procedures", emptyList()) { it.texte(0)!! }
        var avecPhrase = 0
        var avecDelai = 0
        ids.forEach { id ->
            val r = recapitulatif(depot.fiche(id)!!, LangueApp.AR)
            if (r.phrase != null) avecPhrase++
            if (r.delai != null) avecDelai++
        }
        println("récapitulatif : ${ids.size} fiches, $avecPhrase avec phrase, $avecDelai avec délai reconnu")
        assertTrue(avecPhrase >= ids.size * 0.9)
    }
}
