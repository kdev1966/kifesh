package com.kdev66.kifesh.donnees

/**
 * Lecture et écriture SQL minimales : le cache des fiches Dalil (étape 5) écrit dans la base, sur Android
 * (`SQLiteDatabase`) comme dans les tests JVM (JDBC, sur une copie de la vraie base).
 */
interface Base : Lecteur {
    /** Exécute une instruction ; renvoie le nombre de lignes modifiées (0 pour une instruction sans effet de ligne). */
    fun executer(sql: String, args: List<Any?> = emptyList()): Int

    /** Tout ou rien : une exception annule les écritures du bloc. */
    fun <T> transaction(bloc: () -> T): T
}
