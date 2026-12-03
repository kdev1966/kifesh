package com.kdev66.kifesh.recherche

import com.kdev66.kifesh.donnees.Lecteur
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Candidats par le sens (PRD § 5.2, étape 3) : les vecteurs EmbeddingGemma des fiches, calculés par le seeder, chargés
 * une fois (≈ 2 500 × 768 flottants, 8 Mo), et comparés au vecteur de la question par produit scalaire (vecteurs
 * normalisés : c'est le cosinus). Calcul direct, sans index.
 *
 * @param dimension si plus petite que celle de la base, les vecteurs sont coupés et renormalisés (Matryoshka) : sert à
 *   comparer 768 et 256 dans l'évaluation.
 */
class Sens(lecteur: Lecteur, dimension: Int? = null) {

    /** `embeddings.model` de la base (nom + SHA-256 du GGUF), ou `null` si la base n'a pas de vecteurs. */
    val modele: String?
    val dimension: Int
    private val ids: List<String>
    private val vecteurs: FloatArray

    init {
        val lignes = lecteur.lignes("SELECT procedure_id, model, dim, vector FROM embeddings ORDER BY procedure_id") { l ->
            Triple(l.texte(0)!!, l.texte(1)!!, l.octets(3)!!).also { check(l.entier(2)!!.toInt() * 4 == it.third.size) }
        }
        modele = lignes.map { it.second }.distinct().also { check(it.size <= 1) { "vecteurs de plusieurs modèles : $it" } }
            .singleOrNull()
        val stockee = lignes.firstOrNull()?.third?.size?.div(4) ?: 0
        this.dimension = minOf(dimension ?: stockee, stockee)
        ids = lignes.map { it.first }
        vecteurs = FloatArray(ids.size * this.dimension)
        lignes.forEachIndexed { i, (_, _, octets) ->
            couper(depuisOctets(octets), this.dimension).copyInto(vecteurs, i * this.dimension)
        }
    }

    val disponible: Boolean get() = ids.isNotEmpty()

    /**
     * Les [n] fiches les plus proches du vecteur de la question (complet : il est coupé ici), parmi celles que [garder]
     * accepte, de la plus proche à la moins proche.
     */
    fun proches(question: FloatArray, n: Int, garder: (String) -> Boolean = { true }): List<Pair<String, Double>> {
        if (!disponible) return emptyList()
        val q = couper(question, dimension)
        val scores = ArrayList<Pair<String, Double>>(ids.size)
        for (i in ids.indices) {
            if (!garder(ids[i])) continue
            var produit = 0.0
            val debut = i * dimension
            for (j in 0 until dimension) produit += q[j] * vecteurs[debut + j]
            scores += ids[i] to produit
        }
        return scores.sortedByDescending { it.second }.take(n)
    }

    companion object {
        /** Les [dimension] premières valeurs, renormalisées. */
        fun couper(vecteur: FloatArray, dimension: Int): FloatArray {
            require(vecteur.size >= dimension) { "vecteur de ${vecteur.size} valeurs, $dimension attendues" }
            val coupe = vecteur.copyOf(dimension)
            val norme = sqrt(coupe.sumOf { it.toDouble() * it }).toFloat()
            check(norme > 0f) { "vecteur nul" }
            for (j in coupe.indices) coupe[j] /= norme
            return coupe
        }

        /** Flottants 32 bits petit-boutistes, comme les écrit le seeder. */
        fun depuisOctets(octets: ByteArray): FloatArray {
            val v = FloatArray(octets.size / 4)
            ByteBuffer.wrap(octets).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(v)
            return v
        }
    }
}
