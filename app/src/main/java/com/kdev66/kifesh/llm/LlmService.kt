package com.kdev66.kifesh.llm

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface EtatMoteur {
    /** Fichier du modèle introuvable. */
    data object Absent : EtatMoteur
    data object Decharge : EtatMoteur
    data object Chargement : EtatMoteur
    data object Pret : EtatMoteur
    data object Occupe : EtatMoteur
    data class Erreur(val message: String) : EtatMoteur
}

data class InfosMoteur(
    val etat: EtatMoteur,
    val chargements: Int = 0,
    val dernierChargementMs: Long? = null,
)

/**
 * Moteur LLM unique de l'application (≈ 800 Mo sur un téléphone de 4 Go) :
 * chargé à la demande, libéré après [delaiInactiviteMs] sans travail, rechargé au prochain appel.
 * Les travaux passent un par un ([utiliser]).
 */
class LlmService(
    /** Le fichier du modèle, relu à chaque usage : Google Play peut le poser pendant que l'app tourne ([LivraisonModeles]). */
    private val fichierModele: () -> File,
    private val scope: CoroutineScope,
    private val delaiInactiviteMs: Long = DELAI_INACTIVITE_MS,
    /** Dossier privé où la consigne déjà lue est gardée d'un chargement à l'autre (null : relue à chaque fois). */
    private val dossierCache: File? = null,
) {
    private val engine = LlamaEngine()
    private val mutex = Mutex()
    private var dechargement: Job? = null   // lu et écrit sous [mutex]

    private val modelFile: File get() = fichierModele()

    private val _infos = MutableStateFlow(InfosMoteur(etatAuRepos()))
    val infos: StateFlow<InfosMoteur> = _infos.asStateFlow()

    val cheminModele: String get() = modelFile.absolutePath

    /** Sans fichier modèle, inutile de tenter un travail (il échouerait). */
    val modelePresent: Boolean get() = modelFile.isFile

    /**
     * Exécute [travail] avec le moteur chargé, en le chargeant si besoin.
     * [travail] est bloquant (natif) : il tourne sur Dispatchers.Default.
     */
    suspend fun <T> utiliser(travail: (LlamaEngine) -> T): T = mutex.withLock {
        dechargement?.cancel()
        try {
            if (!engine.loaded) charger()
            maj(EtatMoteur.Occupe)
            withContext(Dispatchers.Default) { travail(engine) }
        } finally {
            if (engine.loaded) {
                maj(EtatMoteur.Pret)
                programmerDechargement()
            }
        }
    }

    /** Demande l'arrêt de la génération en cours (pris en compte au token suivant). */
    fun arreter() {
        engine.stop()
    }

    /** Mémoire critique : libère tout de suite, sauf si un travail est en cours. */
    fun liberer(raison: String) {
        scope.launch {
            if (!mutex.tryLock()) {
                Log.i(TAG, "libération demandée ($raison) : travail en cours, modèle gardé")
                return@launch
            }
            try {
                dechargement?.cancel()
                val etaitCharge = engine.loaded
                decharger()
                Log.i(TAG, "libération ($raison) : " + if (etaitCharge) "modèle libéré" else "rien à libérer")
            } finally {
                mutex.unlock()
            }
        }
    }

    private suspend fun charger() {
        if (!modelFile.isFile) {
            maj(EtatMoteur.Absent)
            error("Modèle introuvable : ${modelFile.absolutePath}")
        }
        maj(EtatMoteur.Chargement)
        // Non annulable : un chargement natif interrompu laisserait le modèle en mémoire sans suivi.
        val ms = try {
            withContext(NonCancellable + Dispatchers.Default) {
                engine.load(modelFile.absolutePath, N_CTX, nThreads = 0).also {
                    // La consigne lue avant le dernier déchargement : sur un téléphone de 4 Go, le modèle est libéré pour
                    // le modèle de sens, et la relire coûtait ≈ 9 s (Redmi Note 8, 18/10/2026).
                    val repris = fichierCache()?.let { f -> runCatching { engine.reprendreCache(f) }.getOrDefault(0) } ?: 0
                    if (repris > 0) Log.i(TAG, "consigne reprise du cache : $repris tokens")
                }
            }
        } catch (e: Exception) {
            maj(EtatMoteur.Erreur(e.message ?: "Échec du chargement"))
            throw e
        }
        _infos.update { it.copy(chargements = it.chargements + 1, dernierChargementMs = ms) }
    }

    private fun programmerDechargement() {
        dechargement = scope.launch {
            delay(delaiInactiviteMs)
            mutex.withLock {
                if (engine.loaded) {
                    decharger()
                    Log.i(TAG, "modèle libéré après ${delaiInactiviteMs / 1000} s sans travail")
                }
            }
        }
    }

    /** À appeler sous [mutex]. */
    private suspend fun decharger() {
        if (!engine.loaded) return
        withContext(NonCancellable + Dispatchers.Default) {
            fichierCache()?.let { f -> runCatching { engine.garderCache(f) }.onFailure { Log.w(TAG, "cache non gardé : ${it.message}") } }
            engine.unload()
        }
        maj(etatAuRepos())
    }

    /**
     * Le cache de la consigne, propre à ce fichier modèle (nom et taille) : celui d'un autre modèle n'est jamais repris.
     * Il ne contient que la consigne, jamais une question ([LlamaEngine.garderCache]).
     */
    private fun fichierCache(): File? = dossierCache?.let { File(it, "${modelFile.name}-${modelFile.length()}.consigne") }

    private fun etatAuRepos(): EtatMoteur = if (modelFile.isFile) EtatMoteur.Decharge else EtatMoteur.Absent

    private fun maj(etat: EtatMoteur) = _infos.update { it.copy(etat = etat) }

    companion object {
        /** Gemma 3 1B instruit, poids QAT de Google en Q4_0 (ggml-org, ≈ 720 Mo) : arbitre entre fiches candidates (PRD § 5.2). */
        const val MODEL_FILE = "gemma-3-1b-it-qat-Q4_0.gguf"
        const val NOM_MODELE = "Gemma 3 1B"
        const val N_CTX = 2048
        /** Valeur de départ, à ajuster après mesure (rechargement ≈ 2,5–4 s sur le Redmi Note 8). */
        const val DELAI_INACTIVITE_MS = 60_000L
        private const val TAG = "KifeshMoteur"
    }
}
