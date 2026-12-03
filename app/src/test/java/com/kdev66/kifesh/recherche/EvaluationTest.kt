package com.kdev66.kifesh.recherche

import com.kdev66.kifesh.donnees.DepotFiches
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager
import java.util.Locale

/**
 * Joue le jeu d'évaluation (PRD § 8, étape 3) avec la recherche « mots seuls » de l'app, sur la vraie base, et
 * enregistre le score dans `seeder/rapports/evaluation-mots.md` et `.json`.
 *
 * Le test n'échoue pas sur le score : les seuils d'acceptation se fixent après la première mesure (PRD § 8). Il échoue
 * seulement si le jeu est mal formé (fiche attendue absente de la base).
 *
 * Mesures, sur les questions qui ont une fiche attendue :
 * - **1re place** et **3 premières** : une fiche attendue y figure ;
 * - **aucune réponse** : aucune candidate ;
 * - **ouverture juste / fausse** : l'app ouvre directement une fiche, attendue ou non (une ouverture fausse est le cas
 *   le plus coûteux : la personne lit la mauvaise démarche) ;
 * - **clarification** : l'app demande le lieu ou le cas avant d'ouvrir.
 * Sur les questions hors sujet : aucune fiche ne doit s'ouvrir.
 */
class EvaluationTest {

    private data class Question(val numero: Int, val q: String, val langue: String, val lieu: Lieu, val attendu: List<String>)

    private data class Issue(
        val question: Question,
        val ids: List<String>,
        val evident: Boolean,
        val clarification: Boolean,
    ) {
        val premier get() = ids.firstOrNull() in question.attendu
        val dansLesTrois get() = ids.take(3).any { it in question.attendu }
        val aucune get() = ids.isEmpty()
        val ouvertureJuste get() = evident && premier
        val ouvertureFausse get() = evident && !premier
    }

    @Test
    fun `jouer le jeu d'évaluation, mots seuls`() {
        val json = Json.parseToJsonElement(
            checkNotNull(javaClass.getResource("/evaluation/questions.json")) { "questions.json absent" }.readText(),
        ).jsonObject
        val relu = json.getValue("relu").jsonPrimitive.boolean
        val questions = json.getValue("questions").jsonArray.map { it.jsonObject }.map { o ->
            Question(
                numero = o.getValue("numero").jsonPrimitive.int,
                q = o.getValue("q").jsonPrimitive.content,
                langue = o.getValue("langue").jsonPrimitive.content,
                lieu = if (o.getValue("lieu").jsonPrimitive.content == "etranger") Lieu.ETRANGER else Lieu.TUNISIE,
                attendu = o.getValue("attendu").jsonArray.map { it.jsonPrimitive.content },
            )
        }

        val chemin = System.getProperty("kifesh.db") ?: error("propriété kifesh.db absente")
        DriverManager.getConnection("jdbc:sqlite:file:$chemin?mode=ro").use { connexion ->
            val lecteur = LecteurJdbc(connexion)
            val recherche = Recherche(lecteur)
            val depot = DepotFiches(lecteur)

            val absentes = questions.flatMap { q -> q.attendu.filter { depot.fiche(it) == null }.map { "q${q.numero} $it" } }
            assertTrue("fiches attendues absentes de la base : $absentes", absentes.isEmpty())

            val issues = questions.map { q ->
                val r = recherche.chercher(q.q, q.lieu)
                Issue(q, r.candidats.map { it.id }, r.evident, r.lieuAPreciser || r.casAPreciser.isNotEmpty())
            }
            val seed = lecteur.lignes("SELECT value FROM meta WHERE key = 'seed_date'") { it.texte(0)!! }.single()
            val dossier = File(System.getProperty("kifesh.rapports") ?: error("propriété kifesh.rapports absente"))
            File(dossier, "evaluation-mots.md").writeText(markdown(issues, relu, seed, depot))
            File(dossier, "evaluation-mots.json").writeText(resume(issues, relu, seed))
            println(File(dossier, "evaluation-mots.md").readText().lines().take(16).joinToString("\n"))

            // Balayage du seuil de couverture, pour le réglage (sortie de test seulement, rien n'est écrit).
            val avecFiche = questions.filter { it.attendu.isNotEmpty() }
            for (seuil in listOf(0.0, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0)) {
                val r = Recherche(lecteur, couvertureMinimale = seuil)
                val res = avecFiche.map { q -> q to r.chercher(q.q, q.lieu) }
                val juste = res.count { (q, x) -> x.evident && x.candidats.first().id in q.attendu }
                val fausse = res.count { (q, x) -> x.evident && x.candidats.first().id !in q.attendu }
                println("couverture ≥ $seuil : ouverture juste ${pourcent(juste, avecFiche.size)}, fausse ${pourcent(fausse, avecFiche.size)}")
            }
        }
    }

    private fun pourcent(n: Int, total: Int) = if (total == 0) "–" else String.format(Locale.ROOT, "%.0f %%", 100.0 * n / total)

    private fun ligne(nom: String, issues: List<Issue>): String {
        val n = issues.size
        return "| $nom | $n | ${pourcent(issues.count { it.premier }, n)} | ${pourcent(issues.count { it.dansLesTrois }, n)} | " +
            "${pourcent(issues.count { it.aucune }, n)} | ${pourcent(issues.count { it.ouvertureJuste }, n)} | " +
            "${pourcent(issues.count { it.ouvertureFausse }, n)} | ${pourcent(issues.count { it.clarification }, n)} |"
    }

    private fun markdown(issues: List<Issue>, relu: Boolean, seed: String, depot: DepotFiches): String {
        val avecFiche = issues.filter { it.question.attendu.isNotEmpty() }
        val horsSujet = issues - avecFiche.toSet()
        val titres = depot.apercus(issues.flatMap { it.ids.take(3) + it.question.attendu }.distinct())
        fun titre(id: String) = titres[id]?.let { it.titreFr ?: it.titreAr } ?: id
        val ratees = avecFiche.filter { !it.premier || it.ouvertureFausse }

        return buildString {
            appendLine("# Évaluation de la recherche : mots seuls")
            appendLine()
            appendLine("Base du $seed, ${issues.size} questions (${horsSujet.size} hors sujet). " +
                if (relu) "Jeu relu." else "**Jeu non relu par un locuteur tunisien : score provisoire.**")
            appendLine("Produit par `EvaluationTest` (app, recherche FTS + alias). Le lieu de chaque question est celui " +
                "déjà choisi dans l'app ; le cas n'est jamais fourni.")
            appendLine()
            appendLine("| Langue | Questions | 1re place | 3 premières | Aucune réponse | Ouverture juste | Ouverture fausse | Clarification |")
            appendLine("|---|---|---|---|---|---|---|---|")
            appendLine(ligne("**toutes**", avecFiche))
            avecFiche.groupBy { it.question.langue }.toSortedMap().forEach { (langue, groupe) -> appendLine(ligne(langue, groupe)) }
            appendLine()
            appendLine("Hors sujet : ${horsSujet.count { it.evident }} fiche(s) ouverte(s) à tort sur ${horsSujet.size} questions, " +
                "${horsSujet.count { it.ids.isNotEmpty() }} avec des candidates proposées.")
            appendLine()
            appendLine("## Questions ratées (${ratees.size})")
            appendLine()
            appendLine("Bonne fiche pas en 1re place, ou fiche ouverte à tort.")
            appendLine()
            ratees.forEach { issue ->
                val q = issue.question
                val marque = if (issue.ouvertureFausse) " — **ouverte à tort**" else ""
                appendLine("- q${q.numero} [${q.langue}, ${q.lieu.code}] « ${q.q} »$marque")
                appendLine("  - attendu : ${q.attendu.joinToString(" ; ") { titre(it) }}")
                appendLine("  - obtenu : " + (issue.ids.take(3).joinToString(" ; ") { titre(it) }.ifEmpty { "aucune candidate" }))
            }
            horsSujet.filter { it.evident }.forEach { issue ->
                appendLine("- q${issue.question.numero} hors sujet « ${issue.question.q} » — **ouverte à tort** : ${titre(issue.ids.first())}")
            }
        }
    }

    private fun resume(issues: List<Issue>, relu: Boolean, seed: String): String {
        val avecFiche = issues.filter { it.question.attendu.isNotEmpty() }
        val horsSujet = issues - avecFiche.toSet()
        fun taux(n: Int) = String.format(Locale.ROOT, "%.4f", n.toDouble() / avecFiche.size)
        return """
            {
             "mode": "mots",
             "seed_date": "$seed",
             "jeu_relu": $relu,
             "questions": ${avecFiche.size},
             "hors_sujet": ${horsSujet.size},
             "premiere_place": ${taux(avecFiche.count { it.premier })},
             "trois_premieres": ${taux(avecFiche.count { it.dansLesTrois })},
             "aucune_reponse": ${taux(avecFiche.count { it.aucune })},
             "ouverture_juste": ${taux(avecFiche.count { it.ouvertureJuste })},
             "ouverture_fausse": ${taux(avecFiche.count { it.ouvertureFausse })},
             "clarification": ${taux(avecFiche.count { it.clarification })},
             "hors_sujet_ouverts": ${horsSujet.count { it.evident }}
            }
        """.trimIndent() + "\n"
    }
}
