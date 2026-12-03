package com.kdev66.kifesh.dalil

import com.kdev66.kifesh.donnees.Lecteur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Les requêtes de l'API Dalil, lues dans `meta` (PRD § 2.1) : une nouvelle base les corrige sans nouveau code. */
data class ConfigDalil(val requetes: Map<String, String>, val index: String) {
    fun url(cle: String): String = requetes[cle] ?: error("requête Dalil « $cle » absente de la base")

    companion object {
        fun depuisBase(lecteur: Lecteur): ConfigDalil {
            val meta = lecteur.lignes("SELECT key, value FROM meta WHERE key IN ('dalil_requetes', 'dalil_index')") {
                it.texte(0)!! to it.texte(1)!!
            }.toMap()
            val requetes = Json.parseToJsonElement(meta["dalil_requetes"] ?: error("meta.dalil_requetes absent")).jsonObject
                .mapValues { it.value.jsonPrimitive.content }
            return ConfigDalil(requetes, meta["dalil_index"] ?: error("meta.dalil_index absent"))
        }
    }
}

/**
 * Appels à Dalil depuis le téléphone (PRD § 6, § 10) : une requête à la fois, au plus une par seconde, `User-Agent`
 * qui nomme l'app, jamais de rechargement complet. Seulement la recherche d'une question manquée et le
 * rafraîchissement d'une fiche consultée.
 */
class ClientDalil(private val config: ConfigDalil) {

    /** La recherche (`176`) : jusqu'à 100 fiches complètes, ≈ 2 Mo. */
    suspend fun chercher(texte: String): List<FicheDalil> =
        LectureDalil.recherche(lire(config.url("recherche"), "param1" to config.index, "param2" to texte))

    /** Fiche à jour par son uuid : en-tête et morceaux (cinq petites requêtes). */
    suspend fun rafraichir(ancienne: FicheDalil): FicheDalil {
        fun morceau(cle: String) = config.url(cle)
        val u = ancienne.uuid
        return LectureDalil.rafraichie(
            ancienne,
            entete = lire(morceau("entete"), "param1" to u),
            conditions = lire(morceau("conditions"), "param1" to u),
            documents = lire(morceau("documents"), "param1" to u),
            etapes = lire(morceau("etapes"), "param1" to u),
            lois = lire(morceau("lois"), "param1" to u),
        )
    }

    private suspend fun lire(url: String, vararg parametres: Pair<String, String>): String = politesse.withLock {
        val attente = dernier + INTERVALLE_MS - System.currentTimeMillis()
        if (attente > 0) delay(attente)
        try {
            withContext(Dispatchers.IO) {
                val adresse = url.toHttpUrl().newBuilder().apply { parametres.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
                val requete = Request.Builder().url(adresse).header("User-Agent", USER_AGENT).build()
                client.newCall(requete).execute().use { reponse ->
                    if (!reponse.isSuccessful) throw IOException("Dalil : HTTP ${reponse.code}")
                    reponse.body?.string() ?: throw IOException("Dalil : réponse vide")
                }
            }
        } finally {
            dernier = System.currentTimeMillis()
        }
    }

    companion object {
        private const val USER_AGENT = "Kifesh (application Android, hors ligne d'abord)"
        private const val INTERVALLE_MS = 1_000L

        // Partagés par tous les clients du processus : l'écran et les tâches de fond se suivent.
        private val politesse = Mutex()
        @Volatile private var dernier = 0L
        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        }
    }
}
