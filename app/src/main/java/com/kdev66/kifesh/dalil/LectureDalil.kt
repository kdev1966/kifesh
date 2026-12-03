package com.kdev66.kifesh.dalil

import com.kdev66.kifesh.donnees.Sections
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant

/** Une fiche lue sur Dalil, prête à entrer dans le cache (`procedures`, `is_preseeded = 0`). */
data class FicheDalil(
    val uuid: String,
    val titreAr: String,
    val sections: Sections,
    val ministereAr: String,
    val structureAr: String,
    val montant: Double?,
    /** Secondes depuis 1970 (date de publication sur Dalil). */
    val dateContenu: Long?,
) {
    val id: String get() = "dalil:$uuid"
    val lien: String get() = LIEN_FICHE.format(uuid)

    companion object {
        const val LIEN_FICHE = "https://dalil.gov.tn/frontoffice/map/procedure/%s"
    }
}

/**
 * Lecture des réponses de l'API Dalil (claudedocs/spike-dalil.md) : même logique que `lire_fiche` du seeder
 * (`seeder/src/kifesh_seeder/dalil.py`), pour qu'une fiche mise en cache par l'app ressemble à une fiche livrée.
 */
object LectureDalil {
    private const val LIEUX_MAX = 3

    /** Les fiches d'une réponse de la recherche (`176`) ; celles sans uuid ou sans titre sont ignorées. */
    fun recherche(json: String): List<FicheDalil> {
        val data = Json.parseToJsonElement(json).jsonObject["data"] as? JsonArray ?: error("réponse Dalil sans « data »")
        return data.mapNotNull { (it as? JsonObject)?.let(::fiche) }
    }

    fun fiche(brute: JsonObject): FicheDalil? {
        val uuid = brute.texte("uuid").ifEmpty { return null }
        val titre = brute.texte("legal_name_ar").ifEmpty { return null }
        val montant = montant(brute["fee_amount"])
        val sections = Sections(
            conditions = textes(brute["necessary_condition"], "procedure_necessary_condition"),
            documents = textes(brute["required_document"], "procedure_required_document"),
            etapes = textes(brute["completion_stage"], "procedure_completion_stage", ordre = "display_order"),
            lieu = lieux(brute),
            delai = brute.texte("procedure_processing_deadline"),
            frais = frais(brute["procedure_fee"], montant),
            textesDeLoi = textes(brute["legal_reference"], "procedure_legal_reference", ordre = "display_order"),
        )
        val publication = (brute["publication_date"] as? JsonPrimitive)?.longOrNull
        return FicheDalil(
            uuid = uuid,
            titreAr = titre,
            sections = sections,
            ministereAr = libelles(brute["ministry"]).joinToString("، "),
            structureAr = libelles(brute["structure"]).joinToString("، "),
            montant = montant,
            dateContenu = publication?.div(1000),
        )
    }

    /**
     * Rafraîchit une fiche par son uuid (PRD § 6) : en-tête `110` (titre, délai, frais, publication) et morceaux
     * `113`–`116` (conditions, pièces, étapes, textes de loi). Ministère, administration et lieu ne viennent pas de
     * ces appels : ils sont gardés de [ancienne].
     */
    fun rafraichie(ancienne: FicheDalil, entete: String, conditions: String, documents: String, etapes: String, lois: String): FicheDalil {
        val tete = (Json.parseToJsonElement(entete) as? JsonArray)?.firstOrNull() as? JsonObject
            ?: error("en-tête Dalil vide pour ${ancienne.uuid}")
        check(tete.texte("uuid") == ancienne.uuid) { "en-tête Dalil d'une autre fiche" }
        val montant = montant(tete["fee_amount"])
        val publication = tete.texte("publication_date").takeIf { it.isNotEmpty() }
            ?.let { runCatching { Instant.parse(it).epochSecond }.getOrNull() }
        return ancienne.copy(
            titreAr = tete.texte("legal_name_ar").ifEmpty { ancienne.titreAr },
            montant = montant,
            dateContenu = publication ?: ancienne.dateContenu,
            sections = ancienne.sections.copy(
                conditions = textes(Json.parseToJsonElement(conditions), "description"),
                documents = textes(Json.parseToJsonElement(documents), "name"),
                etapes = textes(Json.parseToJsonElement(etapes), "description", ordre = "order"),
                delai = tete.texte("procedure_processing_deadline"),
                frais = frais(tete["procedure_fee"], montant),
                textesDeLoi = textes(Json.parseToJsonElement(lois), "description", ordre = "order"),
            ),
        )
    }

    private fun JsonObject.texte(cle: String): String = espaces((this[cle] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content)

    private fun espaces(texte: String?): String = texte.orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun textes(elements: JsonElement?, cle: String, ordre: String? = null): List<String> {
        val liste = (elements as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val triee = if (ordre == null) liste else liste.sortedBy { (it[ordre] as? JsonPrimitive)?.longOrNull ?: 0L }
        return triee.map { it.texte(cle) }.filter { it.isNotEmpty() }
    }

    private fun libelles(elements: JsonElement?): List<String> =
        (elements as? JsonArray)?.mapNotNull { (it as? JsonObject)?.texte("label") }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    /** Les bureaux qui reçoivent le dossier ; au-delà de quelques-uns, la page Dalil fait foi. */
    private fun lieux(brute: JsonObject): String {
        val bureaux = (brute["rel_structure_receiving"] as? JsonArray).orEmpty()
            .flatMap { (it as? JsonObject)?.get("receiving_structure")?.let { r -> r as? JsonArray }.orEmpty() }
        val noms = libelles(JsonArray(bureaux))
        return if (noms.size > LIEUX_MAX) noms.take(LIEUX_MAX).joinToString("، ") + " …" else noms.joinToString("، ")
    }

    private fun montant(valeur: JsonElement?): Double? {
        val m = (valeur as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
        return m?.takeIf { it > 0 }
    }

    private fun frais(payant: JsonElement?, montant: Double?): String {
        val p = (payant as? JsonPrimitive)?.takeUnless { it is JsonNull }?.booleanOrNull
        return when {
            p == false -> "مجانية"
            montant != null -> "${if (montant % 1.0 == 0.0) montant.toLong().toString() else montant.toString()} دينار"
            p == true -> "بمقابل"
            else -> ""
        }
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
