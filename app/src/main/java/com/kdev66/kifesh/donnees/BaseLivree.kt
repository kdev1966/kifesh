package com.kdev66.kifesh.donnees

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * La base construite par le seeder, livrée dans les assets (`kifesh.db`, PRD § 3.1), copiée au premier lancement.
 *
 * Gradle place à côté son empreinte SHA-256 (`kifesh.db.sha256`) : une nouvelle base dans une mise à jour de l'app
 * est détectée et recopiée. La fusion avec les fiches mises en cache (PRD § 7.2) viendra avec le cache Dalil
 * (étape 5) ; d'ici là la base ne contient que des fiches livrées et peut être remplacée sans perte.
 */
object BaseLivree {
    private const val ASSET = "kifesh.db"
    private const val EMPREINTE = "kifesh.db.sha256"

    /** À appeler hors du fil principal : la première copie lit environ 11 Mo. */
    fun ouvrir(context: Context): SQLiteDatabase {
        val fichier = context.getDatabasePath(ASSET)
        val marque = File(fichier.parentFile, "$ASSET.sha256")
        val attendue = context.assets.open(EMPREINTE).bufferedReader().use { it.readText().trim() }
        if (!fichier.exists() || !marque.exists() || marque.readText().trim() != attendue) {
            copier(context, fichier)
            marque.writeText(attendue)
        }
        return SQLiteDatabase.openDatabase(
            fichier.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        )
    }

    private fun copier(context: Context, destination: File) {
        destination.parentFile?.mkdirs()
        val provisoire = File(destination.parentFile, "$ASSET.tmp")
        context.assets.open(ASSET).use { entree -> provisoire.outputStream().use { entree.copyTo(it) } }
        File(destination.path + "-journal").delete()
        File(destination.path + "-wal").delete()
        File(destination.path + "-shm").delete()
        check(provisoire.renameTo(destination)) { "copie de la base impossible : $destination" }
    }
}
