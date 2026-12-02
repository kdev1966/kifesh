package com.kdev66.kifesh.llm

/**
 * Réglages d'échantillonnage. [seed] = [RANDOM_SEED] → graine aléatoire.
 * [grammar] : grammaire GBNF qui contraint la sortie (null = texte libre).
 */
data class SamplingParams(
    val temp: Float,
    val topK: Int,
    val topP: Float,
    val minP: Float,
    val repeatPenalty: Float,
    val repeatLastN: Int = 64,
    val seed: Int = RANDOM_SEED,
    val grammar: String? = null,
) {
    companion object { const val RANDOM_SEED = -1 }
}
