package com.kdev66.kifesh.donnees

import android.database.sqlite.SQLiteDatabase

class LecteurAndroid(private val base: SQLiteDatabase) : Lecteur {
    override fun <T> lignes(sql: String, args: List<String>, lire: (Ligne) -> T): List<T> =
        base.rawQuery(sql, args.toTypedArray()).use { curseur ->
            val ligne = object : Ligne {
                override fun texte(colonne: Int): String? = if (curseur.isNull(colonne)) null else curseur.getString(colonne)
                override fun entier(colonne: Int): Long? = if (curseur.isNull(colonne)) null else curseur.getLong(colonne)
                override fun octets(colonne: Int): ByteArray? = if (curseur.isNull(colonne)) null else curseur.getBlob(colonne)
            }
            buildList { while (curseur.moveToNext()) add(lire(ligne)) }
        }
}
