package com.kdev66.kifesh.llm

import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** Mesures d'une génération. Durées en ms. */
data class GenStats(
    val promptTokens: Int,
    val reusedTokens: Int,      // repris du cache (consigne identique au prompt précédent)
    val prefillMs: Long,
    val ttftMs: Long,           // du début du prefill au 1er token (-1 si aucun token)
    val genTokens: Int,
    val genMs: Long,            // après le prefill, jusqu'à la fin
    val tokensPerSec: Double,   // débit de décodage, du 1er au dernier token
    val stopped: Boolean,
)

/**
 * Enveloppe le pont JNI : template de chat du modèle, boucle de génération en streaming, mesures.
 * Toutes les méthodes sont bloquantes → à appeler hors du thread principal.
 */
class LlamaEngine {

    @Volatile var loaded = false
        private set

    @Volatile private var stopRequested = false
    /** Dernière consigne lue : c'est elle que [garderCache] met de côté. */
    @Volatile private var derniereConsigne: String? = null
    @Volatile private var closed = false

    /** Charge le modèle et prépare le contexte. Renvoie le temps de chargement (ms). */
    fun load(modelPath: String, nCtx: Int, nThreads: Int): Long {
        check(!closed) { "Moteur fermé" }
        loaded = false
        if (!File(modelPath).isFile) error("Fichier introuvable : $modelPath")
        LlamaBridge.nativeInit()
        val t0 = SystemClock.elapsedRealtime()
        val rc = LlamaBridge.nativeLoad(modelPath)
        if (rc != 0) error("Échec du chargement du modèle (code $rc) — chemin: $modelPath")
        val rp = LlamaBridge.nativePrepare(nCtx, nThreads)
        if (rp != 0) {
            LlamaBridge.nativeUnload()
            error("Échec de la préparation du contexte (code $rp)")
        }
        // close() pendant le chargement : on libère ce qui vient d'être chargé.
        if (closed) { LlamaBridge.nativeUnload(); error("Moteur fermé") }
        loaded = true
        return SystemClock.elapsedRealtime() - t0
    }

    /**
     * Génère une réponse en streaming. [onText] reçoit du texte déjà recomposé (UTF-8 complet).
     * Renvoie les mesures une fois terminé ou arrêté via [stop].
     * Garder [systemPrompt] identique d'un appel à l'autre évite de le relire.
     */
    fun generate(
        systemPrompt: String,
        userPrompt: String,
        nPredict: Int,
        sampling: SamplingParams,
        onText: (String) -> Unit,
    ): GenStats {
        check(loaded) { "Modèle non chargé" }
        stopRequested = false

        val s = sampling
        val rs = LlamaBridge.nativeSetSampler(
            s.temp, s.topK, s.topP, s.minP, s.repeatPenalty, s.repeatLastN, s.seed,
            s.grammar?.toByteArray(Charsets.UTF_8),
        )
        when (rs) {
            0 -> Unit
            3 -> error("Grammaire invalide")
            else -> error("Échec de la création du sampler (code $rs)")
        }

        val formatted = LlamaBridge.nativeFormatChat(
            systemPrompt.toByteArray(Charsets.UTF_8),
            userPrompt.toByteArray(Charsets.UTF_8),
        ) ?: error("Template de chat du modèle non supporté")

        derniereConsigne = systemPrompt
        val tStart = SystemClock.elapsedRealtime()
        val nPrompt = LlamaBridge.nativeProcessPrompt(formatted, nPredict)
        when {
            nPrompt == -3 -> error("Prompt trop long pour le contexte (nCtx)")
            nPrompt < 0 -> error("Échec du traitement du prompt (code $nPrompt)")
        }
        val tPrefillEnd = SystemClock.elapsedRealtime()
        val nReused = LlamaBridge.nativeReusedTokens()

        val decoder = Utf8StreamDecoder()
        var count = 0
        var tFirst = -1L
        var tLast = -1L
        while (!stopRequested) {
            val bytes = LlamaBridge.nativeNextToken() ?: break
            tLast = SystemClock.elapsedRealtime()
            if (count == 0) tFirst = tLast
            count++
            val text = decoder.decode(bytes)
            if (text.isNotEmpty()) onText(text)
        }
        val tail = decoder.finish()
        if (tail.isNotEmpty()) onText(tail)
        val tEnd = SystemClock.elapsedRealtime()

        val tps = if (count > 1 && tLast > tFirst) (count - 1) * 1000.0 / (tLast - tFirst) else 0.0
        return GenStats(
            promptTokens = nPrompt,
            reusedTokens = nReused,
            prefillMs = tPrefillEnd - tStart,
            ttftMs = if (count > 0) tFirst - tStart else -1L,
            genTokens = count,
            genMs = tEnd - tPrefillEnd,
            tokensPerSec = tps,
            stopped = stopRequested,
        )
    }

    /** Demande l'arrêt de la génération en cours (pris en compte au token suivant). */
    fun stop() { stopRequested = true }

    /**
     * Met de côté, dans [fichier], la consigne déjà lue (sans la question), pour la reprendre au prochain chargement
     * ([reprendreCache]). À appeler avant [unload]. false s'il n'y avait rien à garder.
     */
    fun garderCache(fichier: File): Boolean {
        val consigne = derniereConsigne ?: return false
        if (!loaded) return false
        val prefixe = LlamaBridge.nativeFormatChat(consigne.toByteArray(Charsets.UTF_8), ByteArray(0)) ?: return false
        return LlamaBridge.nativeSaveCache(fichier.absolutePath, prefixe) == 0
    }

    /** Reprend la consigne gardée par [garderCache] : nombre de tokens repris (0 : elle sera relue). */
    fun reprendreCache(fichier: File): Int =
        if (loaded && fichier.isFile) LlamaBridge.nativeLoadCache(fichier.absolutePath) else 0

    /** Libère le modèle. Sûr pendant une génération : le natif attend la fin du token en cours. */
    fun unload() {
        loaded = false
        LlamaBridge.nativeUnload()
    }

    /** Arrête et libère définitivement (fin du ViewModel). */
    fun close() {
        closed = true
        stopRequested = true
        unload()
    }
}

/** Décode un flux UTF-8 reçu par fragments : un token peut couper un caractère (accent, emoji). */
private class Utf8StreamDecoder {
    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var pending = ByteArray(0)

    /** Texte disponible ; une séquence incomplète en fin de fragment reste en attente. */
    fun decode(bytes: ByteArray): String = run(pending + bytes, endOfInput = false)

    /** Vide l'attente : une séquence tronquée devient U+FFFD. */
    fun finish(): String = run(pending, endOfInput = true)

    private fun run(input: ByteArray, endOfInput: Boolean): String {
        val inBuf = ByteBuffer.wrap(input)
        val out = CharBuffer.allocate(input.size + 1)   // 1 octet donne au plus 1 caractère
        decoder.decode(inBuf, out, endOfInput)
        if (endOfInput) {
            decoder.flush(out)
            decoder.reset()
        }
        pending = ByteArray(inBuf.remaining()).also { inBuf.get(it) }
        return String(out.array(), 0, out.position())
    }
}
