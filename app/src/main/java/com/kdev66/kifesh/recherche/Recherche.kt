package com.kdev66.kifesh.recherche

import com.kdev66.kifesh.donnees.Lecteur
import com.kdev66.kifesh.texte.Normalisation
import kotlin.math.ln

/** Une fiche proposée, avec son score (plus haut = meilleur). */
data class Candidat(
    val id: String,
    val score: Double,
    val parTitreOuAlias: Boolean,
    /** La question contient en entier un alias de cette fiche. */
    val aliasEntier: Boolean,
)

/** Où est la personne : sert à écarter les fiches de l'autre public (PRD § 5.2, clarification). */
enum class Lieu(val code: String) { TUNISIE("tunisie"), ETRANGER("etranger") }

/**
 * @property evident une fiche est nettement en tête, ou elle seule a un alias contenu en entier dans la question :
 *   l'app l'ouvre directement (PRD § 5.2, décision). Sinon elle montre les candidates.
 * @property lieuAPreciser le lieu n'est pas connu et les candidates proches mêlent fiches « en Tunisie » et
 *   « à l'étranger » : l'app demande d'abord où est la personne, et n'ouvre rien d'elle-même.
 */
data class Resultat(val candidats: List<Candidat>, val evident: Boolean, val lieuAPreciser: Boolean = false)

/**
 * Recherche par les mots (PRD § 5.2, étape 2) : FTS4 pour trouver les candidates, puis un classement fait ici.
 *
 * FTS4 n'a pas de score : on récupère toutes les fiches qui contiennent au moins un mot de la question, et l'on
 * compte chaque mot trouvé selon sa rareté (idf), avec plus de poids dans le titre et les alias. Un alias présent
 * en entier dans la question (« نخرج باسبور », « carte d'identité ») ajoute un bonus. Les mots sont comparés sans
 * l'article `ال` initial, pour que « الباسبور » retrouve « باسبور ».
 *
 * Les tables de titres et d'alias sont chargées une fois (≈ 2 500 titres) : construire hors du fil principal.
 */
class Recherche(private val lecteur: Lecteur) {

    private val nombreDeFiches: Int =
        lecteur.lignes("SELECT count(*) FROM procedures") { it.entier(0)!!.toInt() }.single()

    private val titres = HashMap<String, Set<String>>()

    /** Public de chaque fiche : `tunisie`, `etranger` ou `tous`. */
    private val audiences = HashMap<String, String>()

    init {
        lecteur.lignes("SELECT id, title_ar, title_fr, audience FROM procedures") { l ->
            val id = l.texte(0)!!
            titres[id] = cles(listOfNotNull(l.texte(1), l.texte(2)).joinToString(" ")).toSet()
            audiences[id] = l.texte(3)!!
        }
    }

    private val alias: Map<String, List<List<String>>> =
        lecteur.lignes("SELECT procedure_id, alias_norm FROM procedure_aliases") { l -> l.texte(0)!! to cles(l.texte(1)!!) }
            .filter { it.second.isNotEmpty() }
            .groupBy({ it.first }, { it.second })

    /** @param lieu si connu, seules les fiches de ce public et celles pour tous sont gardées. */
    fun chercher(question: String, lieu: Lieu? = null, maximum: Int = 5): Resultat {
        val scores = HashMap<String, Candidat>()
        for (variante in Normalisation.variantesQuestion(question)) {
            for (candidat in classer(variante)) {
                val ancien = scores[candidat.id]
                if (ancien == null || candidat.score > ancien.score) scores[candidat.id] = candidat
            }
        }
        // À score égal, une fiche pour la Tunisie passe avant une fiche pour l'étranger.
        val tries = scores.values
            .filter { lieu == null || audiences[it.id] == lieu.code || audiences[it.id] == "tous" }
            .sortedWith(compareByDescending<Candidat> { it.score }.thenBy { AUDIENCES.indexOf(audiences[it.id]) }.thenBy { it.id })
        val premiers = tries.take(maximum)
        val tete = premiers.firstOrNull() ?: return Resultat(emptyList(), evident = false)
        val proches = premiers.filter { it.score >= PROCHE * tete.score }.map { audiences[it.id] }
        val lieuAPreciser = lieu == null && "tunisie" in proches && "etranger" in proches
        val evident = !lieuAPreciser && tete.parTitreOuAlias && (
            tries.size == 1 ||
                tete.score >= ECART_EVIDENT * tries[1].score ||
                (tete.aliasEntier && tries.drop(1).none { it.aliasEntier })
            )
        return Resultat(premiers, evident, lieuAPreciser)
    }

    private fun classer(variante: String): List<Candidat> {
        val sequence = cles(variante)
        val motsQuestion = sequence.filter(::estInformatif).distinct()
        if (motsQuestion.isEmpty()) return emptyList()

        val requete = motsQuestion.flatMap(::formes).distinct().joinToString(" OR ") { "\"$it\"" }
        val documents = lecteur.lignes(
            "SELECT procedure_id, text_norm FROM procedures_fts WHERE text_norm MATCH ?",
            listOf(requete),
        ) { l -> l.texte(0)!! to l.texte(1)!!.split(' ').mapTo(HashSet(), ::cle) }

        val presence = documents.associate { (id, mots) -> id to motsQuestion.filter { it in mots } }
        val frequence = HashMap<String, Int>()
        presence.values.forEach { trouves -> trouves.forEach { frequence.merge(it, 1, Int::plus) } }
        fun idf(mot: String) = ln(1.0 + nombreDeFiches.toDouble() / (frequence[mot] ?: 1))

        return presence.mapNotNull { (id, trouves) ->
            if (trouves.isEmpty()) return@mapNotNull null
            val titre = titres[id].orEmpty()
            val aliasDeLaFiche = alias[id].orEmpty()
            val motsAlias = aliasDeLaFiche.flatMapTo(HashSet()) { it }
            var score = 0.0
            var parTitreOuAlias = false
            for (mot in trouves) {
                val dansTitre = mot in titre
                val dansAlias = mot in motsAlias
                if (dansTitre || dansAlias) parTitreOuAlias = true
                score += idf(mot) * (1.0 + (if (dansTitre) POIDS_TITRE else 0.0) + (if (dansAlias) POIDS_ALIAS else 0.0))
            }
            val aliasEntiers = aliasDeLaFiche.filter { contientSuite(sequence, it) }
            val meilleurAlias = aliasEntiers.maxOfOrNull { a -> a.filter { it in motsQuestion }.sumOf(::idf) } ?: 0.0
            score += BONUS_ALIAS_ENTIER * meilleurAlias
            Candidat(id, score, parTitreOuAlias, aliasEntier = meilleurAlias > 0.0)
        }
    }

    companion object {
        private const val POIDS_TITRE = 2.0
        private const val POIDS_ALIAS = 3.0
        private const val BONUS_ALIAS_ENTIER = 2.0
        private const val ECART_EVIDENT = 1.5

        /** Une candidate « proche » de la première : au moins cette part de son score. */
        private const val PROCHE = 0.4
        private val AUDIENCES = listOf("tunisie", "tous", "etranger")

        /** Mots-outils, déjà normalisés : ils n'aident pas à choisir une fiche. */
        private val MOTS_VIDES: Set<String> = (
            // français (liste de darija-core, complétée)
            "le la les un une des du de et ou mais je tu il elle nous vous ils elles on est sont pour avec sans dans " +
                "sur chez que qui quoi pas plus tres bien bon merci bonjour salut voila meme aussi faire fait avoir " +
                "etre tout tous toute ma mon mes ce cet cette ces comment quel quelle quels quelles au aux en par " +
                "je veux voudrais dois faut ai suis " +
                // arabe et darija
                "في من علي الي عن او ما لا هل مع ان التي الذي هذا هذه كيفاش كيف شنوه شنوا شنيه باش نحب نجم وين " +
                "قداش علاش امتي"
            ).split(' ').filter { it.isNotEmpty() }.toSet()

        /** Mots normalisés pour la comparaison : texte FTS, puis sans l'article `ال`. */
        internal fun cles(texte: String): List<String> =
            Normalisation.texteFts(texte).split(' ').filter { it.isNotEmpty() }.map(::cle)

        internal fun cle(mot: String): String =
            if (mot.length >= 4 && mot.startsWith("ال")) mot.substring(2) else mot

        private fun estArabe(mot: String) = mot.firstOrNull()?.let { it in '؀'..'ۿ' } == true

        /** Les formes à demander à FTS4 pour retrouver un mot avec ou sans article. */
        private fun formes(mot: String): List<String> = if (estArabe(mot)) listOf(mot, "ال$mot") else listOf(mot)

        private fun estInformatif(mot: String) =
            mot !in MOTS_VIDES && (mot.length >= 2 || mot.all { it.isDigit() })

        private fun contientSuite(sequence: List<String>, motif: List<String>): Boolean {
            if (motif.isEmpty() || motif.size > sequence.size) return false
            return (0..sequence.size - motif.size).any { debut -> motif.indices.all { sequence[debut + it] == motif[it] } }
        }
    }
}
