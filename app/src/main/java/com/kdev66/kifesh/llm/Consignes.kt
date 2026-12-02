package com.kdev66.kifesh.llm

/**
 * Consignes d'EmbeddingGemma pour la recherche (modèle asymétrique) : la fiche et la question ne sont pas présentées
 * de la même façon. Le seeder Python doit produire **exactement** les mêmes chaînes, sinon les vecteurs livrés et ceux
 * des questions ne se comparent plus (PRD § 4, étape 6).
 */
object Consignes {
    /** Une fiche : son titre, puis son texte (titre + ministère + pièces principales). */
    fun fiche(titre: String, texte: String): String =
        "title: ${titre.trim().ifEmpty { "none" }} | text: ${texte.trim()}"

    /** Une question de l'utilisateur, à comparer aux fiches. */
    fun question(texte: String): String = "task: search result | query: ${texte.trim()}"
}
