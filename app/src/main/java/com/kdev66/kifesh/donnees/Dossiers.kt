package com.kdev66.kifesh.donnees

import android.content.Context

/** Pièces cochées d'une fiche : ce que la personne a déjà rassemblé. [total] : nombre de pièces de la fiche. */
data class Dossier(val id: String, val coches: Set<Int>, val total: Int, val maj: Long) {
    val fraction: Float get() = if (total == 0) 0f else coches.size.toFloat() / total
}

/**
 * « Mes dossiers » : les pièces cochées de chaque fiche, gardées sur le téléphone seulement (préférences privées).
 * Une fiche sans pièce cochée n'est plus un dossier.
 */
class Dossiers(context: Context) {

    private val preferences = context.getSharedPreferences("dossiers", Context.MODE_PRIVATE)

    fun lire(id: String): Dossier? = preferences.getString(id, null)?.let { decoder(id, it) }

    /** Coche ou décoche la pièce [index] ; renvoie le dossier à jour. */
    fun basculer(id: String, index: Int, total: Int, maintenant: Long): Dossier {
        val avant = lire(id)?.coches.orEmpty()
        val coches = (if (index in avant) avant - index else avant + index).filter { it in 0 until total }.toSet()
        val dossier = Dossier(id, coches, total, maintenant)
        preferences.edit().apply { if (coches.isEmpty()) remove(id) else putString(id, encoder(dossier)) }.apply()
        return dossier
    }

    /** Les dossiers en cours, le plus récent d'abord. */
    fun tous(): List<Dossier> = preferences.all.mapNotNull { (id, valeur) -> (valeur as? String)?.let { decoder(id, it) } }
        .filter { it.coches.isNotEmpty() }
        .sortedByDescending { it.maj }

    companion object {
        /** « 0,2,5|8|1764720000 » : pièces cochées, total, dernière modification (secondes). */
        fun encoder(d: Dossier): String = "${d.coches.sorted().joinToString(",")}|${d.total}|${d.maj}"

        fun decoder(id: String, texte: String): Dossier? {
            val parties = texte.split("|")
            if (parties.size != 3) return null
            val coches = parties[0].split(",").filter { it.isNotBlank() }.mapNotNull { it.toIntOrNull() }.toSet()
            val total = parties[1].toIntOrNull() ?: return null
            val maj = parties[2].toLongOrNull() ?: return null
            return Dossier(id, coches, total, maj)
        }
    }
}
