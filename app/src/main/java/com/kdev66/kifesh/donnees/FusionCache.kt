package com.kdev66.kifesh.donnees

/**
 * Mise à jour de la base livrée (PRD § 7.2) : la nouvelle base remplace les fiches livrées ; les fiches en cache de
 * l'ancienne (`is_preseeded = 0`) sont gardées si elles manquent à la nouvelle ou si leur copie est plus récente,
 * avec leur vecteur s'il vient du même modèle et de la même dimension. Leur texte plein texte est recalculé avec la
 * normalisation de l'app, celle de la nouvelle base (l'ancien a pu suivre une normalisation antérieure). Les fiches
 * consultées et les questions en attente suivent.
 */
object FusionCache {
    const val ANCIENNE = "ancienne"

    /**
     * À appeler sur la nouvelle base, l'ancienne attachée sous le nom [ANCIENNE] (ATTACH se fait hors transaction).
     * Renvoie le nombre de fiches en cache gardées ; 0 si les schémas diffèrent (rien n'est copié).
     */
    fun fusionner(base: Base): Int {
        val versions = listOf("main", ANCIENNE).map { schema ->
            base.lignes("PRAGMA $schema.user_version") { it.entier(0) }.single()
        }
        if (versions[0] != versions[1]) return 0
        base.executer("PRAGMA foreign_keys = OFF") // les DELETE ci-dessous ne doivent pas emporter les alias livrés
        base.executer(CacheFiches.SCHEMA_APP)
        return base.transaction {
            base.executer("DROP TABLE IF EXISTS temp.gardees")
            base.executer(
                "CREATE TEMP TABLE gardees AS SELECT a.id FROM $ANCIENNE.procedures a " +
                    "LEFT JOIN main.procedures m ON m.id = a.id " +
                    "WHERE a.is_preseeded = 0 AND (m.id IS NULL OR a.fetched_at > m.fetched_at)",
            )
            val n = base.lignes("SELECT count(*) FROM temp.gardees") { it.entier(0)!!.toInt() }.single()
            base.executer("DELETE FROM main.procedures WHERE id IN (SELECT id FROM temp.gardees)")
            base.executer("INSERT INTO main.procedures SELECT * FROM $ANCIENNE.procedures WHERE id IN (SELECT id FROM temp.gardees)")
            base.executer("DELETE FROM main.procedures_fts WHERE procedure_id IN (SELECT id FROM temp.gardees)")
            reindexer(base)
            base.executer("DELETE FROM main.embeddings WHERE procedure_id IN (SELECT id FROM temp.gardees)")
            base.executer(
                "INSERT INTO main.embeddings SELECT e.* FROM $ANCIENNE.embeddings e " +
                    "WHERE e.procedure_id IN (SELECT id FROM temp.gardees) " +
                    "AND EXISTS (SELECT 1 FROM main.embeddings m WHERE m.model = e.model AND m.dim = e.dim)",
            )
            base.executer(
                "INSERT INTO main.pending_queries (query_text, query_norm, created_at, status) " +
                    "SELECT query_text, query_norm, created_at, status FROM $ANCIENNE.pending_queries WHERE status = ?",
                listOf(CacheFiches.EN_ATTENTE),
            )
            val consultations = base.lignes(
                "SELECT 1 FROM $ANCIENNE.sqlite_master WHERE type = 'table' AND name = 'consultations'",
            ) { true }.isNotEmpty()
            if (consultations) {
                base.executer("INSERT OR REPLACE INTO main.consultations SELECT * FROM $ANCIENNE.consultations")
            }
            base.executer("DROP TABLE temp.gardees")
            n
        }
    }

    /** Texte plein texte des fiches gardées, recalculé avec la normalisation de l'app et les alias de la nouvelle base. */
    private fun reindexer(base: Base) {
        class Gardee(val id: String, val titreAr: String, val titreFr: String?, val sectionsAr: String, val sectionsFr: String?)
        val gardees = base.lignes(
            "SELECT id, title_ar, title_fr, sections_ar, sections_fr FROM main.procedures WHERE id IN (SELECT id FROM temp.gardees)",
        ) { Gardee(it.texte(0)!!, it.texte(1)!!, it.texte(2), it.texte(3)!!, it.texte(4)) }
        gardees.forEach { f ->
            val alias = base.lignes("SELECT alias_text FROM main.procedure_aliases WHERE procedure_id = ?", listOf(f.id)) { it.texte(0)!! }
            val texte = CacheFiches.texteIndexe(
                f.titreAr, f.titreFr, alias,
                Sections.depuisJson(f.sectionsAr).documents,
                f.sectionsFr?.let { Sections.depuisJson(it).documents }.orEmpty(),
            )
            base.executer("INSERT INTO main.procedures_fts (procedure_id, text_norm) VALUES (?, ?)", listOf(f.id, texte))
        }
    }
}
