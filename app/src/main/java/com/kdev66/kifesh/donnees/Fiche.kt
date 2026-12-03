package com.kdev66.kifesh.donnees

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Le contenu officiel d'une fiche, tel que la source le donne (PRD § 7.1, `sections_ar` / `sections_fr`). */
data class Sections(
    val conditions: List<String> = emptyList(),
    val documents: List<String> = emptyList(),
    val etapes: List<String> = emptyList(),
    val lieu: String = "",
    val delai: String = "",
    val frais: String = "",
    val textesDeLoi: List<String> = emptyList(),
) {
    /** Même forme que le seeder (`Sections.en_json`, clés triées) : la colonne `sections_ar` d'une fiche en cache. */
    fun enJson(): String = buildJsonObject {
        put("conditions", JsonArray(conditions.map(::JsonPrimitive)))
        put("delai", delai)
        put("documents", JsonArray(documents.map(::JsonPrimitive)))
        put("etapes", JsonArray(etapes.map(::JsonPrimitive)))
        put("frais", frais)
        put("lieu", lieu)
        put("textes_de_loi", JsonArray(textesDeLoi.map(::JsonPrimitive)))
    }.toString()

    companion object {
        fun depuisJson(json: String): Sections {
            val objet = Json.parseToJsonElement(json).jsonObject
            fun liste(cle: String) = (objet[cle] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
            fun texte(cle: String) = (objet[cle] as? JsonPrimitive)?.content.orEmpty()
            return Sections(
                conditions = liste("conditions"),
                documents = liste("documents"),
                etapes = liste("etapes"),
                lieu = texte("lieu"),
                delai = texte("delai"),
                frais = texte("frais"),
                textesDeLoi = liste("textes_de_loi"),
            )
        }
    }
}

data class Fiche(
    val id: String,
    val source: String,
    val sourceUrl: String,
    val sources: List<String>,
    val serviceEnLigne: String?,
    val titreAr: String,
    val titreFr: String?,
    val ministereAr: String?,
    val ministereFr: String?,
    val structureAr: String?,
    val audience: String,
    val sectionsAr: Sections,
    val sectionsFr: Sections?,
    val noteAr: String?,
    val noteFr: String?,
    /** Secondes depuis 1970 ; pour le guide de l'Intérieur, seule l'année (2013) est connue. */
    val dateContenu: Long?,
    val dateCollecte: Long,
)

/** Résumé d'une fiche pour une liste de résultats. */
data class Apercu(
    val id: String,
    val source: String,
    val titreAr: String,
    val titreFr: String?,
    val ministereAr: String?,
    val audience: String,
    /** Ministère en français ; absent pour une fiche Dalil trouvée en ligne (seulement l'arabe). */
    val ministereFr: String? = null,
)

class DepotFiches(private val lecteur: Lecteur) {

    fun fiche(id: String): Fiche? = lecteur.lignes(
        """
        SELECT id, source, source_url, sources, online_service_url, title_ar, title_fr, ministry_ar, ministry_fr,
               structure_ar, audience, sections_ar, sections_fr, update_note_ar, update_note_fr, content_date,
               fetched_at
        FROM procedures WHERE id = ?
        """.trimIndent(),
        listOf(id),
    ) { l ->
        Fiche(
            id = l.texte(0)!!,
            source = l.texte(1)!!,
            sourceUrl = l.texte(2)!!,
            sources = Json.parseToJsonElement(l.texte(3)!!).jsonArray.map { it.jsonPrimitive.content },
            serviceEnLigne = l.texte(4)?.ifBlank { null },
            titreAr = l.texte(5)!!,
            titreFr = l.texte(6)?.ifBlank { null },
            ministereAr = l.texte(7)?.ifBlank { null },
            ministereFr = l.texte(8)?.ifBlank { null },
            structureAr = l.texte(9)?.ifBlank { null },
            audience = l.texte(10)!!,
            sectionsAr = Sections.depuisJson(l.texte(11)!!),
            sectionsFr = l.texte(12)?.let(Sections::depuisJson),
            noteAr = l.texte(13)?.ifBlank { null },
            noteFr = l.texte(14)?.ifBlank { null },
            dateContenu = l.entier(15),
            dateCollecte = l.entier(16)!!,
        )
    }.firstOrNull()

    fun apercus(ids: List<String>): Map<String, Apercu> {
        if (ids.isEmpty()) return emptyMap()
        val marques = ids.joinToString(",") { "?" }
        return lecteur.lignes(
            "SELECT id, source, title_ar, title_fr, ministry_ar, audience, ministry_fr FROM procedures WHERE id IN ($marques)",
            ids,
        ) { l -> Apercu(l.texte(0)!!, l.texte(1)!!, l.texte(2)!!, l.texte(3), l.texte(4), l.texte(5)!!, l.texte(6)?.ifBlank { null }) }
            .associateBy { it.id }
    }
}

