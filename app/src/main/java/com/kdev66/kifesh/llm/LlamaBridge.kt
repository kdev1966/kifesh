package com.kdev66.kifesh.llm

/**
 * Pont JNI vers la lib native `kifeshllm` (llama.cpp). Appels sérialisés côté natif.
 * Les textes passent en octets UTF-8 standard (accents, apostrophes typographiques).
 */
object LlamaBridge {
    init { System.loadLibrary("kifeshllm") }

    external fun nativeInit()
    /** Charge le modèle (libère d'abord celui déjà chargé). 0 si OK. */
    external fun nativeLoad(path: String): Int
    external fun nativePrepare(nCtx: Int, nThreads: Int): Int
    /** (Re)crée le sampler. seed = -1 → graine aléatoire ; grammar = GBNF ou null. 0 si OK, 3 si grammaire invalide. */
    external fun nativeSetSampler(
        temp: Float, topK: Int, topP: Float, minP: Float,
        repeatPenalty: Float, repeatLastN: Int, seed: Int, grammar: ByteArray?,
    ): Int
    /** Formate (system, user) avec le template de chat du modèle chargé. null si template inconnu. */
    external fun nativeFormatChat(system: ByteArray, user: ByteArray): ByteArray?
    /**
     * Tokenise le prompt formaté et décode la partie absente du cache (le début commun avec le
     * prompt précédent est repris). Renvoie le nb de tokens du prompt, négatif si erreur.
     */
    external fun nativeProcessPrompt(prompt: ByteArray, nPredict: Int): Int
    /** Tokens du dernier prompt repris du cache, donc non relus. */
    external fun nativeReusedTokens(): Int
    /** Un token à la fois : ses octets UTF-8 (parfois un fragment), ou null à la fin (EOG/budget/contexte plein). */
    external fun nativeNextToken(): ByteArray?
    /**
     * Garde dans [path] le cache du début commun entre [prefix] (la consigne formatée avec un message vide) et le dernier
     * prompt : la question n'y entre pas. 0 si gardé, 1 rien à garder, 2 échec.
     */
    external fun nativeSaveCache(path: String, prefix: ByteArray): Int
    /** Reprend le cache gardé dans [path] : nombre de tokens repris, 0 si rien d'utilisable. */
    external fun nativeLoadCache(path: String): Int
    /** Libère modèle, contexte et sampler. Sans effet si rien n'est chargé. */
    external fun nativeUnload()
    external fun nativeShutdown()

    // Second modèle (embeddings), état natif séparé.
    /** Charge le modèle d'embeddings. Renvoie la dimension des vecteurs, ≤ 0 si échec. */
    external fun nativeEmbedLoad(path: String, nCtx: Int, nThreads: Int): Int
    /** Vecteur normalisé du texte (tronqué au contexte), null si échec. */
    external fun nativeEmbed(text: ByteArray): FloatArray?
    /** Tokens du dernier texte vectorisé. */
    external fun nativeEmbedTokens(): Int
    external fun nativeEmbedUnload()
}
