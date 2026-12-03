package com.kdev66.kifesh.llm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kdev66.kifesh.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Le modèle de sens (PRD § 3.1) : le même fichier que celui du seeder, épinglé sur un commit de Hugging Face. */
object ModeleSens {
    const val FICHIER = "embeddinggemma-2-Q8_0.gguf"
    const val URL = "https://huggingface.co/unsloth/embeddinggemma-2-GGUF/resolve/" +
        "031f0d4b35536f69ab3509d4893c923264fcf253/embeddinggemma-2-Q8_0.gguf"
    const val TAILLE = 309_855_520L
    const val SHA256 = "6f1bd4ac6c5df7444f9cca7ca36cafe6cfa34cd6f49fefb1e0b4be8143aed8bc"

    /** Comme `embeddings.model` dans la base : des vecteurs d'un autre modèle ne se comparent pas. */
    const val IDENTIFIANT = "$FICHIER@$SHA256"

    /** Dossier des modèles : celui de l'app sur le stockage externe (adb peut y déposer un fichier), sinon l'interne. */
    fun dossier(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    fun fichier(context: Context): File = File(dossier(context), FICHIER)
}

/** Où en est le téléchargement, pour l'écran de recherche. */
data class EtatTelechargement(
    val enCours: Boolean = false,
    /** En file, en attente du réseau demandé (Wi-Fi par défaut). */
    val enAttente: Boolean = false,
    val recu: Long = 0,
    val total: Long = ModeleSens.TAILLE,
    val message: String? = null,
)

/**
 * Télécharge EmbeddingGemma depuis Hugging Face (PRD § 10) : tâche de fond avec notification, qui continue écran éteint,
 * reprend après une coupure (le fichier « .partiel » garde ce qui est arrivé, requête `Range`), et ne met le modèle en
 * place qu'après contrôle de sa taille et de son SHA-256. Wi-Fi par défaut ; données mobiles seulement sur demande.
 * Adapté de `TelechargementModeles` de RokyNote.
 */
class TelechargementModele(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val final = ModeleSens.fichier(applicationContext)
        if (final.isFile && final.length() == ModeleSens.TAILLE) return@withContext Result.success()
        val partiel = File(final.path + ".partiel")
        if (partiel.isFile && partiel.length() > ModeleSens.TAILLE) partiel.delete()
        try {
            telecharger(partiel)
        } catch (e: IOException) {
            Log.i(TAG, "interrompu à ${partiel.length()} octets : ${e.message}")
            return@withContext if (runAttemptCount < 10) Result.retry() else echec("Connexion coupée : réessayez.")
        }
        if (partiel.length() != ModeleSens.TAILLE || empreinte(partiel) != ModeleSens.SHA256) {
            partiel.delete() // fichier abîmé : il sera repris de zéro
            return@withContext if (runAttemptCount < 3) Result.retry() else echec("Le modèle est arrivé abîmé.")
        }
        if (!partiel.renameTo(final)) return@withContext echec("Impossible de ranger le modèle.")
        Log.i(TAG, "${ModeleSens.FICHIER} en place (${ModeleSens.TAILLE} octets, empreinte vérifiée)")
        Result.success()
    }

    private suspend fun telecharger(partiel: File) {
        val deja = if (partiel.isFile) partiel.length() else 0L
        val requete = Request.Builder().url(ModeleSens.URL)
            .header("User-Agent", "Kifesh (Android)")
            .apply { if (deja > 0) header("Range", "bytes=$deja-") }
            .build()
        client.newCall(requete).execute().use { reponse ->
            if (!reponse.isSuccessful) throw IOException("HTTP ${reponse.code}")
            // 206 : la suite du fichier ; 200 : le serveur renvoie tout, on repart de zéro.
            val reprise = reponse.code == 206 && deja > 0
            var recu = if (reprise) deja else 0L
            avancer(recu)
            val corps = reponse.body ?: throw IOException("réponse vide")
            java.io.FileOutputStream(partiel, reprise).use { sortie ->
                corps.byteStream().use { entree ->
                    val tampon = ByteArray(256 * 1024)
                    var dernier = recu
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n)
                        recu += n
                        if (recu - dernier >= 4_000_000) {
                            avancer(recu)
                            dernier = recu
                        }
                    }
                }
            }
            avancer(recu)
        }
    }

    private fun echec(message: String) = Result.failure(workDataOf(MESSAGE to message))

    private suspend fun avancer(recu: Long) {
        setProgress(workDataOf(RECU to recu))
        setForeground(premierPlan(recu))
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = premierPlan(0)

    private fun premierPlan(recu: Long): ForegroundInfo {
        val contexte = applicationContext
        val gestionnaire = contexte.getSystemService(NotificationManager::class.java)
        gestionnaire.createNotificationChannel(
            NotificationChannel(CANAL, contexte.getString(R.string.modele_canal), NotificationManager.IMPORTANCE_LOW),
        )
        val total = ModeleSens.TAILLE
        val notification = NotificationCompat.Builder(contexte, CANAL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(contexte.getString(R.string.modele_notification))
            .setContentText("${recu / 1_000_000} / ${total / 1_000_000} Mo")
            .setProgress(100, (recu * 100 / total).toInt(), false)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(ID_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(ID_NOTIFICATION, notification)
        }
    }

    companion object {
        private const val TAG = "KifeshModele"
        private const val UNIQUE = "telechargement-modele-sens"
        private const val CANAL = "modeles"
        private const val ID_NOTIFICATION = 7_100
        private const val RECU = "recu"
        private const val MESSAGE = "message"

        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        }

        /**
         * Lance (ou relance avec un autre réseau) le téléchargement.
         * @param donneesMobiles `false` : Wi-Fi ou réseau non facturé seulement (par défaut, PRD § 1, principe 4).
         */
        fun lancer(context: Context, donneesMobiles: Boolean) {
            val reseau = if (donneesMobiles) NetworkType.CONNECTED else NetworkType.UNMETERED
            val travail = OneTimeWorkRequestBuilder<TelechargementModele>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(reseau).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, travail)
        }

        fun annuler(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
        }

        fun etat(context: Context): Flow<EtatTelechargement> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(UNIQUE).map { infos ->
                val info = infos.lastOrNull() ?: return@map EtatTelechargement()
                when (info.state) {
                    WorkInfo.State.RUNNING -> EtatTelechargement(enCours = true, recu = info.progress.getLong(RECU, 0))
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> EtatTelechargement(enCours = true, enAttente = true)
                    WorkInfo.State.FAILED -> EtatTelechargement(message = info.outputData.getString(MESSAGE))
                    else -> EtatTelechargement()
                }
            }

        /** SHA-256 du fichier (310 Mo se lisent en quelques secondes). */
        fun empreinte(fichier: File): String {
            val h = MessageDigest.getInstance("SHA-256")
            fichier.inputStream().use { entree ->
                val tampon = ByteArray(1024 * 1024)
                while (true) {
                    val n = entree.read(tampon)
                    if (n < 0) break
                    h.update(tampon, 0, n)
                }
            }
            return h.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
