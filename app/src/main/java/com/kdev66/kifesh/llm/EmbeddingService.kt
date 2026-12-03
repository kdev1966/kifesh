package com.kdev66.kifesh.llm

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Vecteur d'un texte (normalisé) et ce qu'il a coûté. */
class Vecteur(val valeurs: FloatArray, val tokens: Int, val ms: Long)

/**
 * Modèle de sens : EmbeddingGemma 2 (Google, Apache 2.0, partie texte Q8_0 d'unsloth, ≈ 310 Mo). Il rapproche une
 * question en darija, en arabe ou en français d'une fiche en arabe. Chargé à la demande, libéré après
 * [delaiInactiviteMs] sans travail ; [avantChargement] fait de la place (Gemma) sur les petits téléphones.
 * Copié d'AuraNote le 02/12/2026.
 */
class EmbeddingService(
    /** Le fichier du modèle, relu à chaque usage : le téléchargement peut le poser pendant que l'app tourne. */
    private val fichierModele: () -> File,
    private val scope: CoroutineScope,
    private val delaiInactiviteMs: Long = DELAI_INACTIVITE_MS,
    private val avantChargement: () -> Unit = {},
) {
    private val modelFile: File get() = fichierModele()
    private val mutex = Mutex()
    @Volatile private var charge = false  // écrit sous [mutex]

    /** Modèle déjà en mémoire : s'en servir ne coûte pas de chargement (≈ 2 s sur le Redmi). */
    val estCharge: Boolean get() = charge
    private var dechargement: Job? = null // idem

    @Volatile var dernierChargementMs: Long? = null
        private set

    val modelePresent: Boolean get() = modelFile.isFile

    val cheminModele: String get() = modelFile.absolutePath

    /** Vecteur d'une fiche (calculé au build par le seeder ; ici pour les fiches mises en cache). */
    suspend fun vectoriserFiche(titre: String, texte: String): Vecteur = vectoriser(Consignes.fiche(titre, texte))

    /** Vecteur d'une question, à comparer aux fiches. */
    suspend fun vectoriserQuestion(texte: String): Vecteur = vectoriser(Consignes.question(texte))

    /** Charge le modèle à l'avance (la personne commence à écrire) : la première question n'attend pas ≈ 2 s. */
    suspend fun prechauffer() {
        if (charge || !modelePresent) return
        mutex.withLock {
            dechargement?.cancel()
            try {
                if (!charge) charger()
            } finally {
                if (charge) programmerDechargement()
            }
        }
    }

    private suspend fun vectoriser(texte: String): Vecteur = mutex.withLock {
        dechargement?.cancel()
        try {
            if (!charge) charger()
            withContext(Dispatchers.Default) {
                val t0 = SystemClock.elapsedRealtime()
                val valeurs = LlamaBridge.nativeEmbed(texte.toByteArray(Charsets.UTF_8)) ?: error("Échec du calcul du vecteur")
                Vecteur(valeurs, LlamaBridge.nativeEmbedTokens(), SystemClock.elapsedRealtime() - t0)
            }
        } finally {
            if (charge) programmerDechargement()
        }
    }

    /** Mémoire critique : libère tout de suite, sauf si un calcul est en cours. */
    fun liberer(raison: String) {
        scope.launch {
            if (!mutex.tryLock()) return@launch
            try {
                dechargement?.cancel()
                if (charge) {
                    decharger()
                    Log.i(TAG, "libération ($raison) : modèle d'embeddings libéré")
                }
            } finally {
                mutex.unlock()
            }
        }
    }

    private suspend fun charger() {
        check(modelFile.isFile) { "Modèle d'embeddings introuvable : ${modelFile.absolutePath}" }
        avantChargement()
        // Non annulable : un chargement natif interrompu laisserait le modèle en mémoire sans suivi.
        val ms = withContext(NonCancellable + Dispatchers.Default) {
            LlamaBridge.nativeInit()
            val t0 = SystemClock.elapsedRealtime()
            val dimension = LlamaBridge.nativeEmbedLoad(modelFile.absolutePath, N_CTX, nThreads = 0)
            if (dimension <= 0) error("Échec du chargement du modèle d'embeddings (code $dimension)")
            SystemClock.elapsedRealtime() - t0
        }
        charge = true
        dernierChargementMs = ms
        Log.i(TAG, "modèle d'embeddings chargé en $ms ms")
    }

    private fun programmerDechargement() {
        dechargement = scope.launch {
            delay(delaiInactiviteMs)
            mutex.withLock {
                if (charge) {
                    decharger()
                    Log.i(TAG, "modèle d'embeddings libéré après ${delaiInactiviteMs / 1000} s sans travail")
                }
            }
        }
    }

    /** À appeler sous [mutex]. */
    private suspend fun decharger() {
        withContext(NonCancellable + Dispatchers.Default) { LlamaBridge.nativeEmbedUnload() }
        charge = false
    }

    companion object {
        const val MODEL_FILE = ModeleSens.FICHIER
        /** Tokens au plus par texte (≈ 350 mots de français) : la suite d'une fiche très longue est ignorée. */
        const val N_CTX = 512
        const val DELAI_INACTIVITE_MS = 30_000L
        private const val TAG = "KifeshEmbeddings"
    }
}
