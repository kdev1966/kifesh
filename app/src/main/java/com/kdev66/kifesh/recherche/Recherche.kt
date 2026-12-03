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
    /**
     * Part des mots utiles de la question (pondérés par leur rareté) que la fiche contient. Un mot que la base ne
     * connaît pas du tout compte au maximum : « ضاعلي البرمي » n'est couvert qu'à moitié par le duplicata du passeport.
     */
    val couverture: Double = 1.0,
    /** Cosinus avec la question (EmbeddingGemma), si la fiche est parmi les plus proches par le sens. */
    val sens: Double? = null,
)

/** Où est la personne : sert à écarter les fiches de l'autre public (PRD § 5.2, clarification). */
enum class Lieu(val code: String) { TUNISIE("tunisie"), ETRANGER("etranger") }

/** Le cas de la démarche, tiré du titre des fiches (PRD § 5.2, clarification). */
enum class Cas { PREMIERE_FOIS, RENOUVELLEMENT, PERTE }

/**
 * @property evident une fiche est nettement en tête, ou elle seule a un alias contenu en entier dans la question :
 *   l'app l'ouvre directement (PRD § 5.2, décision). Sinon elle montre les candidates.
 * @property lieuAPreciser le lieu n'est pas connu et les candidates proches mêlent fiches « en Tunisie » et
 *   « à l'étranger » : l'app demande d'abord où est la personne, et n'ouvre rien d'elle-même.
 */
data class Resultat(
    val candidats: List<Candidat>,
    val evident: Boolean,
    val lieuAPreciser: Boolean = false,
    /**
     * Les cas à proposer quand les candidates proches couvrent des cas différents (« لأول مرة » / « تجديد » /
     * « ضياع »…) et que le cas n'est pas connu ; vide sinon. L'app n'ouvre alors rien d'elle-même.
     */
    val casAPreciser: List<Cas> = emptyList(),
)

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
class Recherche(
    private val lecteur: Lecteur,
    /** Couverture minimale pour ouvrir une fiche directement ; réglée sur le jeu d'évaluation (étape 3). */
    private val couvertureMinimale: Double = COUVERTURE_MINIMALE,
    /** Vecteurs des fiches (étape 4) ; sans eux, ou sans vecteur de question, la recherche se fait par les mots seuls. */
    private val sens: Sens? = null,
    /** Poids de la liste « sens » dans la fusion (RRF), et cosinus minimal pour qu'une fiche y entre. */
    private val poidsSens: Double = POIDS_SENS,
    private val seuilSens: Double = SEUIL_SENS,
    /**
     * Le sens peut confirmer la fiche en tête des mots : quand elle est aussi la plus proche par le sens (cosinus ≥
     * [seuilSens]), cet accord de deux signaux indépendants tient lieu de l'écart de score et de la couverture des
     * mots. Mesuré sur le jeu d'évaluation le 03/12/2026 : ouvertures justes de 26 à 45 sur 117, aucune fausse de
     * plus, aucune question hors sujet ouverte, avec ou sans lieu connu.
     */
    private val sensDecide: Boolean = true,
    /**
     * Quand les mots suffisent à eux seuls (écart de score et couverture, ou cas confirmé), leur fiche reste en tête
     * après la fusion : « carte grise » (alias entier) ne passe pas derrière la licence de taxi, plus proche par le sens.
     */
    private val motsPrioritaires: Boolean = true,
) {

    private val nombreDeFiches: Int =
        lecteur.lignes("SELECT count(*) FROM procedures") { it.entier(0)!!.toInt() }.single()

    private val titres = HashMap<String, Set<String>>()

    /** Public de chaque fiche : `tunisie`, `etranger` ou `tous`. */
    private val audiences = HashMap<String, String>()

    /** Cas de chaque fiche d'après son titre ; vide pour les fiches qui n'en distinguent pas. */
    private val casDesFiches = HashMap<String, Set<Cas>>()

    init {
        lecteur.lignes("SELECT id, title_ar, title_fr, audience FROM procedures") { l ->
            val id = l.texte(0)!!
            titres[id] = cles(listOfNotNull(l.texte(1), l.texte(2)).joinToString(" ")).toSet()
            audiences[id] = l.texte(3)!!
            casDuTitre(listOfNotNull(l.texte(1), l.texte(2)).joinToString(" ")).takeIf { it.isNotEmpty() }
                ?.let { casDesFiches[id] = it }
        }
    }

    private val alias: Map<String, List<List<String>>> =
        lecteur.lignes("SELECT procedure_id, alias_norm FROM procedure_aliases") { l -> l.texte(0)!! to cles(l.texte(1)!!) }
            .filter { it.second.isNotEmpty() }
            .groupBy({ it.first }, { it.second })

    /**
     * @param lieu si connu, seules les fiches de ce public et celles pour tous sont gardées.
     * @param cas si connu, les fiches d'un autre cas sont écartées (celles sans cas restent).
     * @param vecteur vecteur EmbeddingGemma de la question (complet), si le modèle de sens est là.
     */
    fun chercher(
        question: String,
        lieu: Lieu? = null,
        cas: Cas? = null,
        maximum: Int = 5,
        vecteur: FloatArray? = null,
    ): Resultat {
        val scores = HashMap<String, Candidat>()
        for (variante in Normalisation.variantesQuestion(question)) {
            for (candidat in classer(variante)) {
                val ancien = scores[candidat.id]
                if (ancien == null || candidat.score > ancien.score) scores[candidat.id] = candidat
            }
        }
        // À score égal, une fiche pour la Tunisie passe avant une fiche pour l'étranger.
        fun garder(id: String) = (lieu == null || audiences[id] == lieu.code || audiences[id] == "tous") &&
            (cas == null || casDesFiches[id].let { c -> c == null || cas in c })
        val tries = scores.values
            .filter { garder(it.id) }
            .sortedWith(compareByDescending<Candidat> { it.score }.thenBy { AUDIENCES.indexOf(audiences[it.id]) }.thenBy { it.id })
        val parSens = if (vecteur != null && sens != null) {
            sens.proches(vecteur, CANDIDATS_SENS, ::garder).filter { it.second >= seuilSens }
        } else {
            emptyList()
        }
        val classement = if (parSens.isEmpty()) tries.take(maximum) else fusionner(tries, parSens).take(maximum)
        // La décision (ouvrir, demander le lieu ou le cas) part des mots : le sens classe, complète la liste, et peut
        // confirmer la fiche en tête des mots ([sensDecide]).
        val premiers = tries.take(maximum)
        val tete = premiers.firstOrNull() ?: return Resultat(classement, evident = false)
        val proches = premiers.filter { it.score >= PROCHE * tete.score }
        val publics = proches.map { audiences[it.id] }
        val lieuAPreciser = lieu == null && "tunisie" in publics && "etranger" in publics
        val ecartDeMots = tries.size == 1 ||
            tete.score >= ECART_EVIDENT * tries[1].score ||
            (tete.aliasEntier && tries.drop(1).none { it.aliasEntier })
        val sensConfirme = sensDecide && parSens.firstOrNull()?.first == tete.id
        val enTete = tete.parTitreOuAlias && (ecartDeMots || sensConfirme)
        // Le cas n'est demandé que si aucune fiche ne se détache : « ضاعتلي لاكارط » ouvre la perte sans question.
        val casProches = proches.mapNotNull { casDesFiches[it.id] }
        // Ouvrir directement est l'erreur la plus coûteuse quand la fiche est fausse : il faut aussi que la fiche en
        // tête explique presque toute la question (« j'ai perdu ma carte d'identité » n'ouvre pas la première carte).
        // Quand la personne a choisi le cas et que la fiche en tête est de ce cas, sa réponse tient lieu des mots
        // manquants (« perdu ») : l'écart de score suffit.
        val casConfirme = cas != null && casDesFiches[tete.id]?.contains(cas) == true
        val sur = enTete && (casConfirme || tete.couverture >= couvertureMinimale || sensConfirme)
        val casAPreciser = if (cas == null && !sur && casProches.distinct().size >= 2) {
            Cas.entries.filter { c -> casProches.any { c in it } }
        } else {
            emptyList()
        }
        val surParLesMots = tete.parTitreOuAlias && ecartDeMots && (casConfirme || tete.couverture >= couvertureMinimale)
        val classementFinal = when {
            !motsPrioritaires -> classement
            surParLesMots && classement.first().id != tete.id ->
                (listOf(classement.firstOrNull { it.id == tete.id } ?: tete) + classement.filter { it.id != tete.id }).take(maximum)
            // La question nomme la démarche et presque rien d'autre (alias entier, couverture suffisante) : ces fiches
            // restent devant celles que le sens seul rapproche (« permis de conduire » : renouvellement et duplicata
            // avant la licence de taxi).
            else -> {
                val nommees = tries.filter { it.aliasEntier && it.couverture >= couvertureMinimale }.map { it.id }.toSet()
                if (nommees.isEmpty()) classement else {
                    val parId = classement.associateBy { it.id }
                    (tries.filter { it.id in nommees }.map { parId[it.id] ?: it } + classement.filter { it.id !in nommees }).take(maximum)
                }
            }
        }
        // Avec le sens, la fiche ouverte doit aussi rester en tête après la fusion (sauf si les mots suffisent seuls).
        val evident = !lieuAPreciser && sur && classementFinal.first().id == tete.id
        return Resultat(classementFinal, evident, lieuAPreciser, casAPreciser)
    }

    /**
     * Fusion par rang réciproque (RRF, PRD § 5.2, étape 4) : chaque liste donne 1 / ([RRF_K] + rang) à ses fiches, la
     * liste « sens » avec le poids [poidsSens]. À égalité, le score des mots départage.
     */
    private fun fusionner(parMots: List<Candidat>, parSens: List<Pair<String, Double>>): List<Candidat> {
        val cosinus = parSens.toMap()
        val fusion = HashMap<String, Double>()
        parMots.forEachIndexed { i, c -> fusion.merge(c.id, 1.0 / (RRF_K + i + 1), Double::plus) }
        parSens.forEachIndexed { i, (id, _) -> fusion.merge(id, poidsSens / (RRF_K + i + 1), Double::plus) }
        val connus = parMots.associateBy { it.id }
        return fusion.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenByDescending { connus[it.key]?.score ?: 0.0 })
            .map { (id, _) ->
                connus[id]?.copy(sens = cosinus[id])
                    ?: Candidat(id, score = 0.0, parTitreOuAlias = false, aliasEntier = false, couverture = 0.0, sens = cosinus[id])
            }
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
        val masseQuestion = motsQuestion.sumOf(::idf)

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
            val couverture = trouves.sumOf(::idf) / masseQuestion
            Candidat(id, score, parTitreOuAlias, aliasEntier = meilleurAlias > 0.0, couverture = couverture)
        }
    }

    companion object {
        private const val POIDS_TITRE = 2.0
        private const val POIDS_ALIAS = 3.0
        private const val BONUS_ALIAS_ENTIER = 2.0
        private const val ECART_EVIDENT = 1.5

        /** Voir [Candidat.couverture]. */
        const val COUVERTURE_MINIMALE = 0.6

        /** Fusion (étape 4) : constante du rang réciproque, poids du sens, cosinus minimal, fiches lues par le sens. */
        const val RRF_K = 60.0
        const val POIDS_SENS = 1.0
        const val SEUIL_SENS = 0.7
        private const val CANDIDATS_SENS = 20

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
                // « نحل » : « ouvrir » en darija (« باش نحل شركة ») ; sinon il désignait les ruches (« النحل »).
                "قداش علاش امتي نحل " +
                // « est-ce obligatoire ? », « faut-il encore… ? » : ce qu'on veut savoir, pas la démarche. Sans eux,
                // « النسخة المطابقة للأصل وجوبية » n'était couverte qu'à moitié par sa fiche et n'était pas sûre.
                "obligatoire obligatoires oblige obligee necessaire necessaires besoin exige exigee requis requise " +
                "toujours encore " +
                "وجوبي وجوبيه اجباري اجباريه ضروري ضروريه لازم لازمه لازمني يلزم يلزمني واجب واجبه مازال مازالت مزال"
            ).split(' ').filter { it.isNotEmpty() }.toSet()

        /**
         * Texte à envoyer à la recherche de Dalil (PRD § 6) : les mots arabes utiles de la question normalisée, sans les
         * mots-outils. `null` pour une question en lettres latines : Dalil ne cherche qu'en arabe, et le passage en
         * lettres arabes d'une question française (ou d'arabizi) ne donne pas les mots de ses fiches.
         */
        fun requeteDalil(question: String): String? {
            val variante = Normalisation.variantesQuestion(question).singleOrNull() ?: return null
            return Normalisation.texteFts(variante).split(' ')
                .filter { estArabe(it) && estInformatif(cle(it)) }
                .distinct()
                .takeIf { it.isNotEmpty() }
                ?.joinToString(" ")
        }

        /** Mots normalisés pour la comparaison : texte FTS, puis sans l'article `ال`. */
        internal fun cles(texte: String): List<String> =
            Normalisation.texteFts(texte).split(' ').filter { it.isNotEmpty() }.map(::cle)

        private val MOTS_PERTE = setOf(
            "ضياع", "سرقه", "تلف", "اتلاف", "نظير", "perte", "vol", "deterioration", "duplicata",
        )
        private val MOTS_RENOUVELLEMENT = setOf(
            "تجديد", "تجديده", "تغيير", "تعديل", "renouvellement", "changement", "modification",
        )
        private val PHRASES_PREMIERE_FOIS = listOf("اول مره", "لاول مره", "premiere fois")

        /**
         * Cas d'une fiche d'après son titre. Une perte (vol, détérioration, duplicata) l'emporte : « تغيير بطاقة
         * التعريف على اثر سرقة أو ضياع » est une perte, pas un renouvellement. Une fiche peut être à la fois
         * « première fois » et « renouvellement » (« لأوّل مرّة أو تجديده »).
         */
        internal fun casDuTitre(titre: String): Set<Cas> {
            val mots = cles(titre)
            if (mots.any { it in MOTS_PERTE }) return setOf(Cas.PERTE)
            val texte = mots.joinToString(" ", prefix = " ", postfix = " ")
            return buildSet {
                if (PHRASES_PREMIERE_FOIS.any { " $it " in texte }) add(Cas.PREMIERE_FOIS)
                if (mots.any { it in MOTS_RENOUVELLEMENT }) add(Cas.RENOUVELLEMENT)
            }
        }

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
