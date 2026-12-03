package com.kdev66.kifesh.dalil

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kdev66.kifesh.donnees.CacheFiches
import com.kdev66.kifesh.donnees.Entrepot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Seulement sur un réseau non facturé (Wi-Fi) : aucun appel de fond sur données mobiles (PRD § 1, principe 4). */
private val wifi = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()

/**
 * Questions gardées hors ligne (PRD § 6) : au prochain Wi-Fi, chacune est cherchée sur Dalil et ses premières fiches
 * entrent dans le cache ; la même question, posée à nouveau, les trouve alors dans l'app.
 */
class RechercheEnAttente(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val entrepot = Entrepot.obtenir(applicationContext)
        entrepot.ouvrir()
        val questions = withContext(Dispatchers.IO) { entrepot.cache.questionsEnAttente() }
        for ((id, requete) in questions) {
            try {
                val trouvees = entrepot.dalil.chercher(requete).take(FICHES_PAR_QUESTION)
                entrepot.enregistrer(trouvees.filterNot { entrepot.cache.contient(it.id) })
                withContext(Dispatchers.IO) { entrepot.cache.marquerQuestion(id, CacheFiches.FAITE) }
                Log.i(TAG, "question en attente « $requete » : ${trouvees.size} fiche(s) de Dalil")
            } catch (e: IOException) {
                Log.i(TAG, "Dalil injoignable, reprise plus tard : ${e.message}")
                return if (runAttemptCount < 5) Result.retry() else Result.failure()
            }
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "KifeshDalil"
        private const val FICHES_PAR_QUESTION = 3

        fun lancer(context: Context) {
            val travail = OneTimeWorkRequestBuilder<RechercheEnAttente>().setConstraints(wifi).build()
            WorkManager.getInstance(context).enqueueUniqueWork("dalil-questions", ExistingWorkPolicy.KEEP, travail)
        }
    }
}

/**
 * Rafraîchissement des fiches Dalil consultées, plus vieilles que 30 jours (PRD § 6) : une fois par jour en Wi-Fi,
 * fiche par fiche (cinq petites requêtes chacune), jamais de rechargement complet.
 */
class RafraichissementDalil(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val entrepot = Entrepot.obtenir(applicationContext)
        entrepot.ouvrir()
        val maintenant = System.currentTimeMillis() / 1000
        val ids = withContext(Dispatchers.IO) { entrepot.cache.aRafraichir(maintenant, AGE_MAX_S) }.take(PAR_PASSAGE)
        val nouvelles = ids.mapNotNull { id ->
            val ancienne = withContext(Dispatchers.IO) { entrepot.cache.ficheDalil(id) } ?: return@mapNotNull null
            try {
                entrepot.dalil.rafraichir(ancienne)
            } catch (e: IOException) {
                Log.i(TAG, "rafraîchissement interrompu : ${e.message}")
                return Result.retry()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "$id : réponse inattendue de Dalil (${e.message}), copie gardée")
                null
            }
        }
        entrepot.enregistrer(nouvelles)
        if (nouvelles.isNotEmpty()) Log.i(TAG, "${nouvelles.size} fiche(s) Dalil rafraîchie(s)")
        return Result.success()
    }

    companion object {
        private const val TAG = "KifeshDalil"
        private const val AGE_MAX_S = 30L * 24 * 3600
        private const val PAR_PASSAGE = 20

        fun programmer(context: Context) {
            val travail = PeriodicWorkRequestBuilder<RafraichissementDalil>(1, TimeUnit.DAYS).setConstraints(wifi).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("dalil-rafraichissement", ExistingPeriodicWorkPolicy.KEEP, travail)
        }
    }
}
