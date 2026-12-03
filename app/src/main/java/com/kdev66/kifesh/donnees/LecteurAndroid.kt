package com.kdev66.kifesh.donnees

import android.database.sqlite.SQLiteDatabase

class LecteurAndroid(private val base: SQLiteDatabase) : Base {
    override fun <T> lignes(sql: String, args: List<String>, lire: (Ligne) -> T): List<T> =
        base.rawQuery(sql, args.toTypedArray()).use { curseur ->
            val ligne = object : Ligne {
                override fun texte(colonne: Int): String? = if (curseur.isNull(colonne)) null else curseur.getString(colonne)
                override fun entier(colonne: Int): Long? = if (curseur.isNull(colonne)) null else curseur.getLong(colonne)
                override fun octets(colonne: Int): ByteArray? = if (curseur.isNull(colonne)) null else curseur.getBlob(colonne)
            }
            buildList { while (curseur.moveToNext()) add(lire(ligne)) }
        }

    override fun executer(sql: String, args: List<Any?>): Int = base.compileStatement(sql).use { instruction ->
        args.forEachIndexed { i, a ->
            when (a) {
                null -> instruction.bindNull(i + 1)
                is String -> instruction.bindString(i + 1, a)
                is Long -> instruction.bindLong(i + 1, a)
                is Int -> instruction.bindLong(i + 1, a.toLong())
                is Double -> instruction.bindDouble(i + 1, a)
                is ByteArray -> instruction.bindBlob(i + 1, a)
                else -> error("type SQL non géré : ${a::class}")
            }
        }
        instruction.executeUpdateDelete()
    }

    override fun <T> transaction(bloc: () -> T): T {
        base.beginTransaction()
        try {
            return bloc().also { base.setTransactionSuccessful() }
        } finally {
            base.endTransaction()
        }
    }
}
