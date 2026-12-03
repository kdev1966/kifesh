package com.kdev66.kifesh.dalil

import com.kdev66.kifesh.donnees.CacheFiches
import com.kdev66.kifesh.donnees.FusionCache
import com.kdev66.kifesh.donnees.Sections
import com.kdev66.kifesh.recherche.LecteurJdbc
import com.kdev66.kifesh.recherche.Recherche
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** Cache Dalil (étape 5) : lecture des réponses de l'API, écriture dans une copie de la vraie base, fusion. */
class DalilTest {

    private val dossier = Files.createTempDirectory("kifesh-dalil").toFile()
    private val connexions = mutableListOf<Connection>()

    private fun ressource(nom: String) = checkNotNull(javaClass.getResource("/dalil/$nom")) { nom }.readText()

    /** Une copie de la base livrée, ouverte en écriture, avec la table propre à l'app. */
    private fun copie(nom: String): LecteurJdbc {
        val fichier = File(dossier, nom)
        File(System.getProperty("kifesh.db")!!).copyTo(fichier)
        val c = DriverManager.getConnection("jdbc:sqlite:${fichier.path}").also { connexions += it }
        return LecteurJdbc(c).also { it.executer(CacheFiches.SCHEMA_APP) }
    }

    @After
    fun apres() {
        connexions.forEach { it.close() }
        dossier.deleteRecursively()
    }

    private val trouvees by lazy { LectureDalil.recherche(ressource("recherche-176.json")) }

    @Test
    fun `la lecture de l'app donne la même fiche que le seeder`() {
        assertEquals(2, trouvees.size)
        val f = trouvees.first()
        val base = copie("lecture.db")
        val livree = base.lignes("SELECT title_ar, sections_ar, ministry_ar, structure_ar FROM procedures WHERE id = ?", listOf(f.id)) {
            listOf(it.texte(0), it.texte(1), it.texte(2), it.texte(3))
        }.single()
        assertEquals(livree[0], f.titreAr)
        assertEquals(livree[2], f.ministereAr)
        assertEquals(livree[3], f.structureAr)
        // Le lieu de l'exemple est coupé à 5 bureaux (la vraie réponse en a des centaines) : comparé à part.
        val seeder = Sections.depuisJson(livree[1]!!)
        assertEquals(seeder.copy(lieu = ""), f.sections.copy(lieu = ""))
        assertEquals(seeder.lieu.substringBefore(" …"), f.sections.lieu.substringBefore(" …"))
        assertEquals("مجانية", f.sections.frais)
    }

    @Test
    fun `le rafraîchissement par uuid redonne les mêmes sections`() {
        val f = trouvees.first()
        val vide = f.copy(sections = f.sections.copy(conditions = emptyList(), documents = emptyList(), etapes = emptyList(), textesDeLoi = emptyList()))
        val r = LectureDalil.rafraichie(
            vide, ressource("fiche-110.json"), ressource("fiche-113.json"), ressource("fiche-114.json"),
            ressource("fiche-115.json"), ressource("fiche-116.json"),
        )
        assertEquals(f.sections, r.sections)
        assertEquals(f.titreAr, r.titreAr)
        assertTrue("date de publication lue (ISO)", r.dateContenu != null && r.dateContenu!! > 1_700_000_000)
    }

    @Test
    fun `une fiche mise en cache se trouve par la recherche, et garde un vecteur`() {
        val base = copie("cache.db")
        val cache = CacheFiches(base)
        val nouvelle = trouvees.first().copy(uuid = "00000000-test-cache", titreAr = "رخصة تربية النحل في الواحات")
        assertTrue(!cache.contient(nouvelle.id))
        cache.enregistrer(nouvelle, maintenant = 1_000, vecteur = FloatArray(256) { 1f / 16f }, modele = "m")
        assertTrue(cache.contient(nouvelle.id))
        val r = Recherche(base).chercher("تربية النحل")
        assertEquals(nouvelle.id, r.candidats.first().id)
        assertEquals(listOf<String>(), cache.sansVecteur())
        val ligne = base.lignes("SELECT is_preseeded, audience, fetched_at FROM procedures WHERE id = ?", listOf(nouvelle.id)) {
            Triple(it.entier(0), it.texte(1), it.entier(2))
        }.single()
        assertEquals(Triple(0L, "tous", 1_000L), ligne)

        // Une fiche livrée rafraîchie garde ses alias (une seule ligne, pas de doublon dans le plein texte).
        val livree = trouvees.first()
        cache.enregistrer(livree, maintenant = 2_000)
        assertEquals(1L, base.lignes("SELECT count(*) FROM procedures_fts WHERE procedure_id = ?", listOf(livree.id)) { it.entier(0) }.single())
    }

    @Test
    fun `consultations et questions en attente`() {
        val cache = CacheFiches(copie("suivi.db"))
        val id = trouvees.first().id
        cache.marquerConsultee(id, maintenant = 5_000_000_000)
        cache.marquerConsultee(id, maintenant = 5_000_000_100)
        assertEquals(listOf(id), cache.aRafraichir(maintenant = 5_000_000_100, ageMax = 30L * 24 * 3600))
        cache.garderQuestion("نحب رخصة صيد", "رخصه صيد", 1)
        cache.garderQuestion("رخصة صيد ؟", "رخصه صيد", 2)
        val enAttente = cache.questionsEnAttente()
        assertEquals(listOf("رخصه صيد"), enAttente.map { it.second })
        cache.marquerQuestion(enAttente.single().first, CacheFiches.FAITE)
        assertTrue(cache.questionsEnAttente().isEmpty())
    }

    @Test
    fun `état des données et fiche vérifiée sans changement`() {
        val cache = CacheFiches(copie("etat.db"))
        val avant = cache.etat()
        assertTrue("date de la base lue dans meta", avant.dateBase != null)
        assertTrue(avant.fiches > 2000)
        assertEquals(0, avant.suivies)
        val id = trouvees.first().id
        cache.enregistrer(trouvees.first(), maintenant = 1_000)
        cache.marquerConsultee(id, maintenant = 2_000)
        assertEquals(1, cache.etat().suivies)
        assertEquals(avant.venuesDeDalil + 1, cache.etat().venuesDeDalil)
        // Relue sans changement : seule la date de collecte avance, elle ne sera plus « à rafraîchir ».
        assertEquals(listOf(id), cache.aRafraichir(maintenant = 3_000, ageMax = 0))
        cache.marquerVerifiees(listOf(id), maintenant = 3_000)
        assertTrue(cache.aRafraichir(maintenant = 3_000, ageMax = 0).isEmpty())
    }

    @Test
    fun `une nouvelle base livrée garde le cache de l'ancienne`() {
        val ancienne = copie("ancienne.db")
        val cache = CacheFiches(ancienne)
        val enCache = trouvees.first().copy(uuid = "00000000-test-fusion", titreAr = "رخصة تربية النحل في الواحات")
        cache.enregistrer(enCache, maintenant = 1_000, vecteur = FloatArray(256) { 1f / 16f }, modele = modeleDe(ancienne))
        cache.marquerConsultee(enCache.id, 1_000)
        cache.garderQuestion("سؤال", "سؤال", 1)

        val nouvelle = copie("nouvelle.db")
        nouvelle.executer("ATTACH DATABASE ? AS ${FusionCache.ANCIENNE}", listOf(File(dossier, "ancienne.db").path))
        assertEquals(1, FusionCache.fusionner(nouvelle))
        nouvelle.executer("DETACH DATABASE ${FusionCache.ANCIENNE}")

        assertEquals(enCache.id, Recherche(nouvelle).chercher("تربية النحل").candidats.first().id)
        assertEquals(1L, nouvelle.lignes("SELECT count(*) FROM embeddings WHERE procedure_id = ?", listOf(enCache.id)) { it.entier(0) }.single())
        assertEquals(1L, nouvelle.lignes("SELECT count(*) FROM consultations") { it.entier(0) }.single())
        assertEquals(listOf("سؤال"), CacheFiches(nouvelle).questionsEnAttente().map { it.second })
    }

    @Test
    fun `la fusion réindexe le cache avec la normalisation de l'app`() {
        val ancienne = copie("ancienne.db")
        val enCache = trouvees.first().copy(uuid = "00000000-test-gaf", titreAr = "رخصة تربية النحل في ڨبلي")
        CacheFiches(ancienne).enregistrer(enCache, maintenant = 1_000)
        // Index écrit par une version antérieure, qui gardait le ڨ.
        ancienne.executer("UPDATE procedures_fts SET text_norm = ? WHERE procedure_id = ?", listOf("رخصه تربيه النحل في ڨبلي", enCache.id))

        val nouvelle = copie("nouvelle.db")
        nouvelle.executer("ATTACH DATABASE ? AS ${FusionCache.ANCIENNE}", listOf(File(dossier, "ancienne.db").path))
        assertEquals(1, FusionCache.fusionner(nouvelle))
        nouvelle.executer("DETACH DATABASE ${FusionCache.ANCIENNE}")

        val texte = nouvelle.lignes("SELECT text_norm FROM procedures_fts WHERE procedure_id = ?", listOf(enCache.id)) { it.texte(0)!! }.single()
        assertTrue(texte, texte.contains("قبلي") && !texte.contains("ڨ"))
        assertEquals(enCache.id, Recherche(nouvelle).chercher("النحل في ڨبلي").candidats.first().id)
    }

    @Test
    fun `le rafraîchissement garde le titre français, le service en ligne et les sources de services gov tn`() {
        val base = copie("complements.db")
        val f = trouvees.first()
        val sources = "[\"${f.lien}\",\"https://services.gov.tn/test/\"]"
        base.executer(
            "UPDATE procedures SET title_fr = ?, online_service_url = ?, sources = ? WHERE id = ?",
            listOf("Abeilles des oasis", "https://khadamet.gov.tn/test", sources, f.id),
        )
        CacheFiches(base).enregistrer(f, maintenant = 2_000_000_000)

        val ligne = base.lignes("SELECT title_fr, online_service_url, sources FROM procedures WHERE id = ?", listOf(f.id)) {
            listOf(it.texte(0), it.texte(1), it.texte(2))
        }.single()
        assertEquals(listOf("Abeilles des oasis", "https://khadamet.gov.tn/test", sources), ligne)
        val texte = base.lignes("SELECT text_norm FROM procedures_fts WHERE procedure_id = ?", listOf(f.id)) { it.texte(0)!! }.single()
        assertTrue(texte, texte.contains("abeilles des oasis"))
    }

    @Test
    fun `la fusion reprend les compléments de la nouvelle base pour une fiche gardée`() {
        val f = trouvees.first()
        val ancienne = copie("ancienne-c.db")
        CacheFiches(ancienne).enregistrer(f, maintenant = 2_000_000_000) // copie plus récente : gardée

        val nouvelle = copie("nouvelle-c.db")
        nouvelle.executer(
            "UPDATE procedures SET title_fr = ?, online_service_url = ? WHERE id = ?",
            listOf("Abeilles des oasis", "https://khadamet.gov.tn/test", f.id),
        )
        nouvelle.executer("ATTACH DATABASE ? AS ${FusionCache.ANCIENNE}", listOf(File(dossier, "ancienne-c.db").path))
        assertEquals(1, FusionCache.fusionner(nouvelle))
        nouvelle.executer("DETACH DATABASE ${FusionCache.ANCIENNE}")

        val ligne = nouvelle.lignes("SELECT title_fr, online_service_url, fetched_at FROM procedures WHERE id = ?", listOf(f.id)) {
            listOf(it.texte(0), it.texte(1), it.texte(2))
        }.single()
        assertEquals(listOf("Abeilles des oasis", "https://khadamet.gov.tn/test", "2000000000"), ligne)
        val texte = nouvelle.lignes("SELECT text_norm FROM procedures_fts WHERE procedure_id = ?", listOf(f.id)) { it.texte(0)!! }.single()
        assertTrue(texte, texte.contains("abeilles des oasis"))
    }

    @Test
    fun `texte envoyé à Dalil`() {
        assertEquals("نطلع شهاده احتياج العماده", Recherche.requeteDalil("نحب نطلع شهادة احتياج من العمادة"))
        assertNull("Dalil ne cherche qu'en arabe", Recherche.requeteDalil("passeport volé"))
        assertNull(Recherche.requeteDalil("كيفاش نحب"))
    }

    private fun modeleDe(base: LecteurJdbc) = base.lignes("SELECT model FROM embeddings LIMIT 1") { it.texte(0)!! }.single()
}
