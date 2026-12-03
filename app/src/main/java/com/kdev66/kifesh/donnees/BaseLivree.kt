package com.kdev66.kifesh.donnees

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/**
 * La base construite par le seeder, livrée dans les assets (`kifesh.db`, PRD § 3.1), copiée au premier lancement, puis
 * ouverte en écriture : les fiches Dalil mises en cache y entrent (étape 5).
 *
 * Gradle place à côté son empreinte SHA-256 (`kifesh.db.sha256`) : une nouvelle base dans une mise à jour de l'app est
 * détectée, copiée à côté, reçoit les fiches en cache de l'ancienne ([FusionCache]), puis la remplace.
 */
object BaseLivree {
    private const val ASSET = "kifesh.db"
    private const val EMPREINTE = "kifesh.db.sha256"
    private const val TAG = "KifeshBase"

    /** À appeler hors du fil principal : la première copie lit environ 15 Mo. */
    fun ouvrir(context: Context): SQLiteDatabase {
        val fichier = context.getDatabasePath(ASSET)
        val marque = File(fichier.parentFile, "$ASSET.sha256")
        val attendue = context.assets.open(EMPREINTE).bufferedReader().use { it.readText().trim() }
        if (!fichier.exists() || !marque.exists() || marque.readText().trim() != attendue) {
            installer(context, fichier)
            marque.writeText(attendue)
        }
        return ouvrirEnEcriture(fichier).also { it.execSQL(CacheFiches.SCHEMA_APP) }
    }

    private fun ouvrirEnEcriture(fichier: File) =
        SQLiteDatabase.openDatabase(fichier.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    private fun installer(context: Context, destination: File) {
        destination.parentFile?.mkdirs()
        val provisoire = File(destination.parentFile, "$ASSET.tmp")
        File(provisoire.path + "-journal").delete()
        context.assets.open(ASSET).use { entree -> provisoire.outputStream().use { entree.copyTo(it) } }
        if (destination.exists()) {
            // Une erreur ici coûte le cache, pas l'app : la nouvelle base reste utilisable sans lui.
            try {
                ouvrirEnEcriture(provisoire).use { nouvelle ->
                    nouvelle.execSQL("ATTACH DATABASE ? AS ${FusionCache.ANCIENNE}", arrayOf(destination.path))
                    val gardees = FusionCache.fusionner(LecteurAndroid(nouvelle))
                    nouvelle.execSQL("DETACH DATABASE ${FusionCache.ANCIENNE}")
                    Log.i(TAG, "nouvelle base livrée : $gardees fiche(s) en cache gardée(s)")
                }
            } catch (e: Exception) {
                Log.e(TAG, "fusion du cache impossible : il est perdu", e)
            }
        }
        File(destination.path + "-journal").delete()
        File(destination.path + "-wal").delete()
        File(destination.path + "-shm").delete()
        check(provisoire.renameTo(destination)) { "copie de la base impossible : $destination" }
    }
}
