package com.kdev66.kifesh.recherche

import com.kdev66.kifesh.llm.ModeleSens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.util.Base64
import kotlin.math.abs
import kotlin.math.sqrt

/** Vecteurs de la base livrée (seeder, étape 4) et fusion mots + sens, sur la vraie base. */
class SensTest {

    companion object {
        private lateinit var connexion: Connection
        private lateinit var sens: Sens
        private lateinit var vecteurs: Map<String, FloatArray>

        @BeforeClass @JvmStatic
        fun ouvrir() {
            val chemin = System.getProperty("kifesh.db") ?: error("propriété kifesh.db absente")
            connexion = DriverManager.getConnection("jdbc:sqlite:file:$chemin?mode=ro")
            sens = Sens(LecteurJdbc(connexion))
            val export = Json.parseToJsonElement(
                checkNotNull(SensTest::class.java.getResource("/evaluation/vecteurs-questions.json")).readText(),
            ).jsonObject
            vecteurs = export.getValue("vecteurs").jsonObject.mapValues {
                Sens.depuisOctets(Base64.getDecoder().decode(it.value.jsonPrimitive.content))
            }
        }

        @AfterClass @JvmStatic
        fun fermer() = connexion.close()
    }

    @Test
    fun `la base a les vecteurs du modèle que l'app télécharge`() {
        assertEquals(ModeleSens.IDENTIFIANT, sens.modele)
        val fiches = LecteurJdbc(connexion).lignes("SELECT count(*) FROM procedures") { it.entier(0)!! }.single()
        val avecVecteur = LecteurJdbc(connexion).lignes("SELECT count(*) FROM embeddings") { it.entier(0)!! }.single()
        assertEquals("chaque fiche a son vecteur", fiches, avecVecteur)
    }

    @Test
    fun `couper renormalise`() {
        val v = Sens.couper(floatArrayOf(3f, 4f, 12f), 2)
        assertTrue(abs(v[0] - 0.6f) < 1e-6 && abs(v[1] - 0.8f) < 1e-6)
        val complet = vecteurs.values.first()
        assertEquals(768, complet.size)
        assertTrue(abs(sqrt(complet.sumOf { it.toDouble() * it }) - 1.0) < 1e-4)
    }

    @Test
    fun `le sens remonte la bonne fiche que les mots seuls classent mal`() {
        val lecteur = LecteurJdbc(connexion)
        val motsSeuls = Recherche(lecteur)
        val avecSens = Recherche(lecteur, sens = sens)
        for ((question, attendue) in listOf(
            "passeport volé" to "interieur:02-5",
            "تعويض بطاقة التعريف الوطنية المفقودة" to "interieur:01-4",
        )) {
            assertTrue(question, motsSeuls.chercher(question, Lieu.TUNISIE).candidats.firstOrNull()?.id != attendue)
            val r = avecSens.chercher(question, Lieu.TUNISIE, vecteur = vecteur(question))
            assertEquals(r.candidats.toString(), attendue, r.candidats.first().id)
        }
    }

    @Test
    fun `une question hors sujet n'ouvre aucune fiche, même avec le sens`() {
        val avecSens = Recherche(LecteurJdbc(connexion), sens = sens)
        for (question in listOf("شنوة الطقس غدوة", "recette du couscous au poisson", "نحب نشري تليفون جديد")) {
            val r = avecSens.chercher(question, vecteur = vecteur(question))
            assertTrue("$question : ${r.candidats}", !r.evident)
        }
    }

    @Test
    fun `sans vecteur de question, la recherche reste celle des mots`() {
        val lecteur = LecteurJdbc(connexion)
        val question = "كيفاش نخرج باسبور"
        val motsSeuls = Recherche(lecteur).chercher(question)
        val sansVecteur = Recherche(lecteur, sens = sens).chercher(question)
        assertEquals(motsSeuls, sansVecteur)
    }

    private fun vecteur(q: String) = vecteurs[q] ?: error("« $q » absent de vecteurs-questions.json")
}
