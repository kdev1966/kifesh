package com.kdev66.kifesh.ui

import com.kdev66.kifesh.donnees.Sections

/**
 * Raccourcis de l'accueil. Une situation lance une recherche ordinaire (mots en arabe, que toutes les fiches ont) :
 * aucune catégorie n'est inventée, la recherche fait le tri. `RaccourcisTest` vérifie que chacune trouve des fiches.
 */
data class Situation(val cle: String, val ar: String, val fr: String, val requete: String)

object Raccourcis {
    val situations = listOf(
        Situation("naissance", "ولادة مولود", "Naissance", "مضمون ولادة"),
        Situation("mariage", "زواج", "Mariage", "عقد زواج"),
        Situation("voyage", "سفر للخارج", "Voyage", "جواز سفر"),
        Situation("perte", "ضياع وثيقة", "Document perdu", "ضياع بطاقة التعريف"),
        Situation("voiture", "سيارة", "Voiture", "البطاقة الرمادية"),
        Situation("etudes", "دراسة", "Études", "منحة جامعية"),
    )

    /** Démarches essentielles, choisies à la main (pas un classement d'usage : l'app ne mesure rien). */
    val essentielles = listOf(
        "interieur:02-1", // passeport, première fois ou renouvellement
        "interieur:01-4", // carte d'identité : vol, perte, détérioration
        "interieur:01-1", // carte d'identité, première fois
        "interieur:03-1", // bulletin n° 3
        "dalil:91608055-68a6-4f6e-8247-47d06f5953ea", // extrait de naissance
    )
}

/** Chiffres d'une démarche essentielle : le nombre de pièces et le texte du délai, écrit à l'affichage dans la langue de l'interface. */
data class Resume(val pieces: Int, val texteDelai: String) {
    /** « 15 jours », « 15 يوم », « immédiat » ; `null` si le délai n'est pas reconnu sans ambiguïté. */
    fun delai(langue: LangueApp): String? = duree(texteDelai)?.let { ecrire(it, langue) }
}

fun resume(sections: Sections): Resume = Resume(sections.documents.size, sections.delai)

/** Le premier « nombre + mot » du délai (« خلال 15 يوما من… » → « 15 يوما ») ; `null` s'il n'y en a pas. */
fun delaiCourt(delai: String): String? =
    Regex("""(\d+)\s+(\p{L}+)""").find(delai)?.let { "${it.groupValues[1]} ${it.groupValues[2]}" }
