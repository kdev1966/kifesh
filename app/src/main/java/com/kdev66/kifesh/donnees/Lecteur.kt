package com.kdev66.kifesh.donnees

/**
 * Lecture SQL minimale, pour que la recherche et le dépôt de fiches tournent aussi bien sur Android
 * (`SQLiteDatabase`) que dans les tests JVM (JDBC, sur la vraie `kifesh.db`).
 */
interface Lecteur {
    fun <T> lignes(sql: String, args: List<String> = emptyList(), lire: (Ligne) -> T): List<T>
}

/** Une ligne de résultat ; colonnes numérotées à partir de 0, `null` pour SQL NULL. */
interface Ligne {
    fun texte(colonne: Int): String?
    fun entier(colonne: Int): Long?
    fun octets(colonne: Int): ByteArray?
}
