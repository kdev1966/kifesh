package com.kdev66.kifesh.donnees

import com.kdev66.kifesh.dalil.FicheDalil
import com.kdev66.kifesh.texte.Normalisation
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Les fiches Dalil mises en cache par l'app (PRD § 6, § 7.1) : elles vivent dans la base à côté des fiches livrées,
 * avec `is_preseeded = 0`, leur texte plein texte et, si le modèle de sens est là, leur vecteur. S'y ajoutent les
 * fiches consultées (pour le rafraîchissement) et les questions gardées hors ligne (`pending_queries`).
 */
class CacheFiches(private val base: Base) {

    /** Correspondance ministère arabe → français des fiches livrées : le public « à l'étranger » en dépend. */
    private val ministeresFr: Map<String, String> by lazy {
        base.lignes("SELECT DISTINCT ministry_ar, ministry_fr FROM procedures WHERE source = 'dalil' AND ministry_fr IS NOT NULL") {
            it.texte(0).orEmpty() to it.texte(1)!!
        }.toMap()
    }

    fun contient(id: String): Boolean =
        base.lignes("SELECT 1 FROM procedures WHERE id = ?", listOf(id)) { true }.isNotEmpty()

    /** La fiche telle qu'elle est en base (livrée ou en cache), pour la rafraîchir ; `null` si absente. */
    fun ficheDalil(id: String): FicheDalil? = base.lignes(
        "SELECT title_ar, sections_ar, ministry_ar, structure_ar, fee_amount, content_date FROM procedures WHERE id = ? AND source = 'dalil'",
        listOf(id),
    ) { l ->
        FicheDalil(
            uuid = id.removePrefix("dalil:"),
            titreAr = l.texte(0)!!,
            sections = Sections.depuisJson(l.texte(1)!!),
            ministereAr = l.texte(2).orEmpty(),
            structureAr = l.texte(3).orEmpty(),
            montant = l.texte(4)?.toDoubleOrNull(),
            dateContenu = l.entier(5),
        )
    }.firstOrNull()

    /**
     * Ajoute ou remplace la fiche, son texte plein texte et son vecteur ([vecteur] déjà coupé à la dimension de la
     * base, avec [modele] = `embeddings.model`). Une fiche livrée rafraîchie devient une fiche en cache : elle sera
     * gardée à la prochaine base livrée si elle est plus récente (PRD § 7.2).
     */
    /** Public d'une fiche Dalil, comme le seeder : les fiches des Affaires étrangères sont consulaires. */
    fun audience(fiche: FicheDalil): String =
        if (ministeresFr[fiche.ministereAr]?.startsWith(MINISTERE_ETRANGER_FR) == true) "etranger" else "tous"

    fun enregistrer(fiche: FicheDalil, maintenant: Long, vecteur: FloatArray? = null, modele: String? = null) {
        val ministereFr = ministeresFr[fiche.ministereAr]
        val audience = audience(fiche)
        val sectionsJson = fiche.sections.enJson()
        val valeurs = listOf(
            "dalil", fiche.lien, "[\"${fiche.lien}\"]", null, fiche.titreAr, null,
            fiche.ministereAr.ifEmpty { null }, ministereFr, fiche.structureAr.ifEmpty { null }, audience,
            sectionsJson, null, fiche.montant, null, null, fiche.dateContenu, maintenant,
            empreinte(fiche.titreAr + "\u001f" + sectionsJson), 0L,
        )
        base.transaction {
            // Pas d'INSERT OR REPLACE : il supprimerait la ligne, donc ses alias et son vecteur (ON DELETE CASCADE).
            // Dalil ne donne ni titre français, ni service en ligne, ni autre source : ceux de la base livrée (relus
            // sur services.gov.tn, voir seeder/services_gov.py) sont gardés.
            val modifiees = base.executer(
                "UPDATE procedures SET source = ?, source_url = ?, sources = coalesce(sources, ?), " +
                    "online_service_url = coalesce(online_service_url, ?), title_ar = ?, " +
                    "title_fr = coalesce(title_fr, ?), ministry_ar = ?, ministry_fr = ?, structure_ar = ?, audience = ?, sections_ar = ?, " +
                    "sections_fr = ?, fee_amount = ?, update_note_ar = ?, update_note_fr = ?, content_date = ?, " +
                    "fetched_at = ?, content_hash = ?, is_preseeded = ? WHERE id = ?",
                valeurs + fiche.id,
            )
            if (modifiees == 0) {
                base.executer("INSERT INTO procedures (id, source, source_url, sources, online_service_url, title_ar, " +
                    "title_fr, ministry_ar, ministry_fr, structure_ar, audience, sections_ar, sections_fr, fee_amount, " +
                    "update_note_ar, update_note_fr, content_date, fetched_at, content_hash, is_preseeded) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", listOf(fiche.id) + valeurs)
            }
            // Alias écrits à la main : gardés dans le texte indexé d'une fiche livrée rafraîchie.
            val alias = base.lignes("SELECT alias_text FROM procedure_aliases WHERE procedure_id = ?", listOf(fiche.id)) { it.texte(0)!! }
            val titreFr = base.lignes("SELECT title_fr FROM procedures WHERE id = ?", listOf(fiche.id)) { it.texte(0) }.single()
            base.executer("DELETE FROM procedures_fts WHERE procedure_id = ?", listOf(fiche.id))
            base.executer(
                "INSERT INTO procedures_fts (procedure_id, text_norm) VALUES (?, ?)",
                listOf(fiche.id, texteIndexe(fiche.titreAr, titreFr, alias, fiche.sections.documents)),
            )
            if (vecteur != null && modele != null) enregistrerVecteur(fiche.id, vecteur, modele)
        }
    }

    fun enregistrerVecteur(id: String, vecteur: FloatArray, modele: String) {
        val octets = ByteBuffer.allocate(vecteur.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        vecteur.forEach { octets.putFloat(it) }
        base.executer("DELETE FROM embeddings WHERE procedure_id = ?", listOf(id))
        base.executer("INSERT INTO embeddings VALUES (?, ?, ?, ?)", listOf(id, modele, vecteur.size.toLong(), octets.array()))
    }

    /** Fiches en cache sans vecteur (le modèle de sens est arrivé après elles). */
    fun sansVecteur(): List<String> = base.lignes(
        "SELECT id FROM procedures WHERE is_preseeded = 0 AND id NOT IN (SELECT procedure_id FROM embeddings)",
    ) { it.texte(0)!! }

    fun marquerConsultee(id: String, maintenant: Long) {
        if (base.executer("UPDATE consultations SET opened_at = ? WHERE procedure_id = ?", listOf(maintenant, id)) == 0) {
            base.executer("INSERT INTO consultations (procedure_id, opened_at) VALUES (?, ?)", listOf(id, maintenant))
        }
    }

    /** Fiches Dalil déjà ouvertes dont la copie a plus de [ageMax] secondes (PRD § 6, rafraîchissement). */
    fun aRafraichir(maintenant: Long, ageMax: Long): List<String> = base.lignes(
        "SELECT p.id FROM procedures p JOIN consultations c ON c.procedure_id = p.id " +
            "WHERE p.source = 'dalil' AND p.fetched_at < ? ORDER BY c.opened_at DESC",
        listOf((maintenant - ageMax).toString()),
    ) { it.texte(0)!! }

    /** La copie de ces fiches vient d'être relue sur Dalil, sans changement : seule la date de collecte avance. */
    fun marquerVerifiees(ids: List<String>, maintenant: Long) {
        ids.forEach { base.executer("UPDATE procedures SET fetched_at = ? WHERE id = ?", listOf(maintenant, it)) }
    }

    /** Ce que l'écran des réglages montre des données (PRD § 6). */
    fun etat(): EtatDonnees {
        fun nombre(sql: String) = base.lignes(sql) { it.entier(0) ?: 0L }.single().toInt()
        return EtatDonnees(
            dateBase = base.lignes("SELECT value FROM meta WHERE key = 'seed_date'") { it.texte(0) }.firstOrNull()
                ?.let { runCatching { java.time.OffsetDateTime.parse(it).toEpochSecond() }.getOrNull() },
            fiches = nombre("SELECT count(*) FROM procedures"),
            suivies = nombre("SELECT count(*) FROM consultations c JOIN procedures p ON p.id = c.procedure_id WHERE p.source = 'dalil'"),
            venuesDeDalil = nombre("SELECT count(*) FROM procedures WHERE source = 'dalil' AND is_preseeded = 0"),
        )
    }

    /** Garde une question pour la relancer sur Dalil au prochain Wi-Fi ; une question déjà en attente n'est pas doublée. */
    fun garderQuestion(texte: String, requete: String, maintenant: Long) {
        val deja = base.lignes("SELECT 1 FROM pending_queries WHERE query_norm = ? AND status = ?", listOf(requete, EN_ATTENTE)) { true }
        if (deja.isEmpty()) {
            base.executer(
                "INSERT INTO pending_queries (query_text, query_norm, created_at, status) VALUES (?, ?, ?, ?)",
                listOf(texte, requete, maintenant, EN_ATTENTE),
            )
        }
    }

    /** (id, requête Dalil) des questions en attente, les plus anciennes d'abord. */
    fun questionsEnAttente(): List<Pair<Long, String>> = base.lignes(
        "SELECT id, query_norm FROM pending_queries WHERE status = ? ORDER BY created_at",
        listOf(EN_ATTENTE),
    ) { it.entier(0)!! to it.texte(1)!! }

    fun marquerQuestion(id: Long, statut: String) {
        base.executer("UPDATE pending_queries SET status = ? WHERE id = ?", listOf(statut, id))
    }

    companion object {
        /**
         * Texte plein texte d'une fiche, comme `texte_indexe` du seeder : titres, alias et pièces à fournir, normalisés
         * avec la normalisation de l'app.
         */
        fun texteIndexe(
            titreAr: String,
            titreFr: String?,
            alias: List<String>,
            documentsAr: List<String>,
            documentsFr: List<String> = emptyList(),
        ): String = Normalisation.texteFts(
            (listOf(titreAr, titreFr.orEmpty()) + alias + documentsAr + documentsFr).filter { it.isNotEmpty() }.joinToString(" "),
        )

        const val EN_ATTENTE = "en_attente"
        const val FAITE = "faite"
        private const val MINISTERE_ETRANGER_FR = "Ministère des Affaires étrangères"

        /** Tables propres à l'app, absentes de la base du seeder (créées à l'ouverture). */
        const val SCHEMA_APP = "CREATE TABLE IF NOT EXISTS consultations (procedure_id TEXT PRIMARY KEY, opened_at INTEGER NOT NULL)"

        private fun empreinte(texte: String): String =
            MessageDigest.getInstance("SHA-256").digest(texte.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * @property dateBase date de la base livrée avec l'app (secondes), si elle est connue.
 * @property suivies fiches Dalil déjà ouvertes : ce sont elles qui sont vérifiées sur dalil.gov.tn.
 * @property venuesDeDalil fiches dont la copie vient de dalil.gov.tn plutôt que de la base livrée (mises à jour, ou
 *   trouvées par une recherche sur Dalil).
 */
data class EtatDonnees(val dateBase: Long?, val fiches: Int, val suivies: Int, val venuesDeDalil: Int)
