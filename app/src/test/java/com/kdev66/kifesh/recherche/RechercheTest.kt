package com.kdev66.kifesh.recherche

import com.kdev66.kifesh.donnees.Base
import com.kdev66.kifesh.donnees.DepotFiches
import com.kdev66.kifesh.donnees.Lecteur
import com.kdev66.kifesh.donnees.Ligne
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Lecteur JDBC (sqlite-jdbc) : la même base que l'app, lue sur la JVM. */
class LecteurJdbc(private val connexion: Connection) : Base {
    override fun <T> lignes(sql: String, args: List<String>, lire: (Ligne) -> T): List<T> =
        connexion.prepareStatement(sql).use { requete ->
            args.forEachIndexed { i, a -> requete.setString(i + 1, a) }
            requete.executeQuery().use { r ->
                val ligne = object : Ligne {
                    override fun texte(colonne: Int): String? = r.getString(colonne + 1)
                    override fun entier(colonne: Int): Long? = r.getLong(colonne + 1).takeUnless { r.wasNull() }
                    override fun octets(colonne: Int): ByteArray? = r.getBytes(colonne + 1)
                }
                buildList { while (r.next()) add(lire(ligne)) }
            }
        }

    override fun executer(sql: String, args: List<Any?>): Int = connexion.prepareStatement(sql).use { requete ->
        args.forEachIndexed { i, a -> requete.setObject(i + 1, a) }
        requete.executeUpdate()
    }

    override fun <T> transaction(bloc: () -> T): T {
        val auto = connexion.autoCommit
        connexion.autoCommit = false
        try {
            return bloc().also { connexion.commit() }
        } catch (e: Throwable) {
            connexion.rollback()
            throw e
        } finally {
            connexion.autoCommit = auto
        }
    }
}

/**
 * Fin de l'étape 2 (PRD § 12) : une question en arabe ou en darija ouvre la bonne fiche, sur la vraie base.
 * La base vient du seeder (`seeder/out/kifesh.db`) ; ces cas ne remplacent pas le jeu d'évaluation de l'étape 3.
 */
class RechercheTest {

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

    private fun premier(question: String, lieu: Lieu? = Lieu.TUNISIE, cas: Cas? = null): Resultat {
        val r = recherche.chercher(question, lieu, cas)
        assertTrue("aucun résultat pour « $question »", r.candidats.isNotEmpty())
        return r
    }

    private fun detail(r: Resultat): String {
        val titres = depot.apercus(r.candidats.map { it.id })
        return r.candidats.joinToString("\n") { "  ${it.id} %.2f ${titres[it.id]?.titreAr}".format(it.score) }
    }

    /** La fiche est en tête, et l'app l'ouvre directement (lieu connu : en Tunisie, sauf mention contraire). */
    private fun ouvre(question: String, id: String, lieu: Lieu? = Lieu.TUNISIE, cas: Cas? = null) {
        val r = premier(question, lieu, cas)
        val titres = depot.apercus(r.candidats.map { it.id })
        val detail = r.candidats.joinToString("\n") { "  ${it.id} %.2f ${titres[it.id]?.titreAr}".format(it.score) }
        assertEquals("« $question » :\n$detail", id, r.candidats.first().id)
        assertTrue("« $question » devrait ouvrir la fiche directement :\n$detail", r.evident)
    }

    @Test fun `darija passeport`() = ouvre("كيفاش نخرج الباسبور", "interieur:02-1")

    @Test fun `darija carte perdue`() = ouvre("ضاعتلي بطاقة التعريف", "interieur:01-4")

    /** Darija courante (alias) : les mots français dits en arabe trouvent leur fiche. */
    @Test
    fun `darija courante`() {
        ouvre("الكوبي كونفورم", "interieur:07-2")
        ouvre("ليجاليزاسيون", "interieur:07-1")
        ouvre("نجدد البرمي", "dalil:e171f16e-11c6-4a51-872c-90ff1773a2dc")
        ouvre("ضاعلي البرمي", "dalil:86745ba1-e207-4747-8697-bd4a483720cf")
        ouvre("ضاعتلي الكارت قريز", "dalil:8b3249f6-674d-416a-a502-19b85eb9c277")
        ouvre("باش نحل شركة", "dalil:04a4ed45-de4e-4453-bbf7-c9c3d0834a1a")
        ouvre("نعمل عرس", "interieur:07-3")
    }

    /** « permis de conduire » seul : renouvellement et duplicata en tête, sans ouvrir (ni la licence de taxi). */
    @Test
    fun `permis de conduire seul`() {
        val r = premier("permis de conduire")
        assertTrue(detail(r), !r.evident)
        assertTrue(detail(r), r.candidats.take(2).map { it.id }.toSet() == setOf(
            "dalil:e171f16e-11c6-4a51-872c-90ff1773a2dc", "dalil:86745ba1-e207-4747-8697-bd4a483720cf"))
    }

    /** « carte grise » seule : immatriculation (Transport) et duplicata en tête, sans ouvrir ; jamais la douane. */
    @Test
    fun `carte grise seule`() {
        val r = premier("carte grise")
        assertTrue(detail(r), !r.evident)
        assertTrue(detail(r), r.candidats.take(2).map { it.id }.toSet() == setOf(
            "dalil:839c2661-416d-4dc8-9d4d-c6fb580024a7", "dalil:8b3249f6-674d-416a-a502-19b85eb9c277"))
    }

    /** « est-ce obligatoire ? » ne compte pas : la question parle de la démarche, en arabe comme en français. */
    @Test
    fun `copie conforme obligatoire, en arabe et en français`() {
        ouvre("النسخة المطابقة للأصل وجوبية", "interieur:07-2")
        ouvre("هل نسخة مطابقة للأصل إجبارية", "interieur:07-2")
        ouvre("La copie conforme est obligatoire", "interieur:07-2")
    }

    @Test
    fun `darija renouveler la carte, choix entre modification et perte`() {
        // La carte nationale n'expire pas : « renouveler » = changer une donnée (01-3) ou remplacer (01-4).
        val r = premier("نحب نجدد لاكارط")
        assertTrue(detail(r), r.candidats.take(2).map { it.id }.toSet() == setOf("interieur:01-3", "interieur:01-4"))
        assertTrue(detail(r), !r.evident)
        assertTrue(detail(r), r.casAPreciser.containsAll(listOf(Cas.RENOUVELLEMENT, Cas.PERTE)))
    }

    @Test fun `renouveler la carte, cas renouvellement`() =
        ouvre("نحب نجدد لاكارط", "interieur:01-3", cas = Cas.RENOUVELLEMENT)

    @Test
    fun `carte perdue en français, liste puis ouverture après le choix du cas`() {
        val r = premier("j'ai perdu ma carte d'identité")
        assertTrue(detail(r), !r.evident && Cas.PERTE in r.casAPreciser)
        ouvre("j'ai perdu ma carte d'identité", "interieur:01-4", cas = Cas.PERTE)
    }

    @Test fun `renouveler la carte, cas perte`() = ouvre("نحب نجدد لاكارط", "interieur:01-4", cas = Cas.PERTE)

    @Test
    fun `cas tirés des titres`() {
        assertEquals(setOf(Cas.PREMIERE_FOIS), Recherche.casDuTitre("الحصول على بطاقة التعريف الوطنية لأول مرة"))
        assertEquals(
            setOf(Cas.PREMIERE_FOIS, Cas.RENOUVELLEMENT),
            Recherche.casDuTitre("الحصول على جواز سفر لأوّل مرّة أو تجديده بالنسبة للتونسيّين المقيمين بالتراب التونسي"),
        )
        assertEquals(setOf(Cas.RENOUVELLEMENT), Recherche.casDuTitre("تغيير بطاقة التعريف الوطنية لتعديل البيانات"))
        assertEquals(setOf(Cas.PERTE), Recherche.casDuTitre("تغيير بطاقة التعريف الوطنية على اثر سرقة أو ضياع أو تلف"))
        assertEquals(setOf(Cas.PERTE), Recherche.casDuTitre("استخراج نظير من جواز سفر (من أجل السرقة أو الضياع أو الإتلاف)"))
        assertEquals(emptySet<Cas>(), Recherche.casDuTitre("مضمون ولادة"))
    }

    @Test fun `ancienne carte nationale`() = ouvre("نبدل بطاقة التعريف القومية", "interieur:01-2")

    @Test fun `arabe carte d'identité`() = ouvre("بطاقة التعريف الوطنية", "interieur:01-1")

    @Test
    fun `extrait de naissance sans lieu, la question est posée`() {
        // Dalil a deux fiches consulaires au même titre que la fiche Tunisie.
        val r = premier("مضمون ولادة", lieu = null)
        assertTrue(detail(r), r.lieuAPreciser)
        assertTrue(detail(r), !r.evident)
        assertEquals(detail(r), "manuel:extrait-de-naissance", r.candidats.first().id)
    }

    @Test fun `extrait de naissance en Tunisie`() = ouvre("مضمون ولادة", "manuel:extrait-de-naissance")

    @Test
    fun `extrait de naissance à l'étranger, fiches consulaires seulement`() {
        val r = premier("مضمون ولادة", Lieu.ETRANGER)
        assertTrue(detail(r), r.candidats.none { it.id.startsWith("manuel:") || it.id.startsWith("interieur:01") })
        assertTrue(detail(r), r.candidats.first().id.startsWith("dalil:"))
        assertTrue(detail(r), !r.lieuAPreciser)
    }

    @Test fun `passeport à l'étranger`() = ouvre("كيفاش نخرج الباسبور", "interieur:02-2", Lieu.ETRANGER)

    @Test fun `bulletin numéro 3, lieu demandé`() = assertTrue(recherche.chercher("البطاقة عدد 3").lieuAPreciser)

    @Test
    fun `passeport sans lieu`() {
        val r = premier("كيفاش نخرج الباسبور", lieu = null)
        assertTrue(detail(r), r.lieuAPreciser && !r.evident)
        assertEquals(detail(r), setOf("interieur:02-1", "interieur:02-2"), r.candidats.take(2).map { it.id }.toSet())
    }

    @Test fun `extrait de naissance en ligne`() = ouvre("extrait de naissance en ligne", "manuel:extrait-de-naissance")

    @Test fun `darija extrait de naissance par internet`() =
        ouvre("نحب مضمون ولادة بالانترنات", "manuel:extrait-de-naissance")

    @Test fun `français passeport`() = ouvre("passeport", "interieur:02-1")

    @Test fun `arabizi carte perdue`() = ouvre("dha3etli la carte", "interieur:01-4")

    @Test
    fun `bulletin numéro 3 parmi les premiers`() {
        val ids = premier("البطاقة عدد 3").candidats.map { it.id }
        assertTrue(ids.toString(), ids.any { it.startsWith("interieur:03-") })
    }

    @Test
    fun `question sans mot utile`() {
        val r = recherche.chercher("كيفاش ؟", Lieu.TUNISIE)
        assertTrue(r.candidats.isEmpty())
        assertTrue(!r.evident)
    }

    @Test
    fun `fiche complète lue depuis la base`() {
        val fiche = depot.fiche("interieur:02-1")!!
        assertEquals("tunisie", fiche.audience)
        assertTrue(fiche.sectionsAr.documents.isNotEmpty())
        assertTrue(fiche.sectionsFr!!.documents.isNotEmpty())
        assertNotNull(fiche.noteAr) // note de mise à jour du passeport (fiches manuelles relues)
        assertEquals(1356998400L, fiche.dateContenu)
    }

    @Test
    fun `fiche manuelle avec service en ligne`() {
        val fiche = depot.fiche("manuel:extrait-de-naissance")!!
        assertEquals("https://e-bawaba.tn/auth/login", fiche.serviceEnLigne)
        assertTrue(fiche.sources.size >= 2)
    }
}
