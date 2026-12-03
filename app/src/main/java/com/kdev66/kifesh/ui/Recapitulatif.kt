package com.kdev66.kifesh.ui

import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.Sections

/**
 * « La réponse en bref » : ce que la fiche la plus sûre dit d'essentiel, en une phrase modèle et quelques lignes.
 * Rien n'est rédigé par une IA : les tournures sont fixes, en darija ou en français selon l'interface, et chaque fait
 * vient tel quel de la fiche (nombre de pièces, délai reconnu, lieu, premières pièces). Ce qui n'est pas reconnu sans
 * ambiguïté (un délai « غير محددة », par exemple) n'entre pas dans la phrase.
 */
data class Recapitulatif(
    val id: String,
    /** La phrase d'accueil, dans la langue de l'interface ; `null` si la fiche n'a ni pièces ni délai reconnu. */
    val phrase: String?,
    /** Nombre de pièces à fournir. */
    val pieces: Int,
    /** Délai reconnu, dans la langue de l'interface (« 15 jours », « 15 يوم ») ; `null` sinon. */
    val delai: String?,
    /** Lieu de dépôt, tel quel (première ligne, coupée), dans la langue du contenu ; `null` s'il manque. */
    val lieu: String?,
    /** Les premières pièces, telles quelles (première ligne, coupée), dans la langue du contenu. */
    val premieresPieces: List<String>,
    val enLigne: String?,
)

/** Une durée reconnue dans le texte du délai : [nombre] [unite], ou immédiat (nombre = 0). */
internal data class Duree(val nombre: Int, val unite: Unite)

internal enum class Unite { HEURE, JOUR, SEMAINE, MOIS, IMMEDIAT }

private const val PIECES_MONTREES = 3
private const val LONGUEUR_LIGNE = 90

fun recapitulatif(fiche: Fiche, langue: LangueApp): Recapitulatif {
    // Le contenu dans la langue de l'interface s'il existe (rare en français), sinon l'arabe : comme la fiche.
    val sections: Sections = if (langue == LangueApp.FR) fiche.sectionsFr ?: fiche.sectionsAr else fiche.sectionsAr
    val duree = duree(sections.delai)
    val delai = duree?.let { ecrire(it, langue) }
    return Recapitulatif(
        id = fiche.id,
        phrase = phrase(sections.documents.size, delai, duree?.unite == Unite.IMMEDIAT, fiche.serviceEnLigne != null, langue),
        pieces = sections.documents.size,
        delai = delai,
        lieu = premiereLigne(sections.lieu),
        premieresPieces = sections.documents.take(PIECES_MONTREES).mapNotNull(::premiereLigne),
        enLigne = fiche.serviceEnLigne,
    )
}

/** La phrase modèle. [delai] est déjà écrit dans la langue de l'interface. */
internal fun phrase(pieces: Int, delai: String?, immediat: Boolean, enLigne: Boolean, langue: LangueApp): String? {
    if (pieces == 0 && delai == null) return null
    return if (langue == LangueApp.FR) {
        buildString {
            if (pieces > 0) append("Il vous faut ").append(nombreDePieces(pieces, langue))
            if (delai != null) {
                append(if (pieces > 0) " ; " else "")
                append(if (immediat) "c'est immédiat" else "comptez environ $delai")
            }
            append('.')
            if (enLigne) append(" Vous pouvez aussi faire la démarche en ligne.")
            setCharAt(0, this[0].uppercaseChar())
        }
    } else {
        buildString {
            if (pieces > 0) append("لازمك ").append(nombreDePieces(pieces, langue))
            if (delai != null) {
                append(if (pieces > 0) "، و" else "")
                append(if (immediat) "الخدمة في الحين" else "المدة تقريبا $delai")
            }
            append('.')
            if (enLigne) append(" وتنجم تعملها زادة عن بعد.")
        }
    }
}

/** « 1 pièce », « 8 pièces » ; « وثيقة وحدة », « زوز وثائق », « 8 وثائق », « 12 وثيقة ». */
internal fun nombreDePieces(n: Int, langue: LangueApp): String = when {
    langue == LangueApp.FR -> if (n == 1) "1 pièce" else "$n pièces"
    n == 1 -> "وثيقة وحدة"
    n == 2 -> "زوز وثائق"
    n in 3..10 -> "$n وثائق"
    else -> "$n وثيقة"
}

/**
 * Avancement d'un dossier. En français, l'accord suit les pièces prêtes (« 0 pièce prête sur 8 », « 1 pièce prête »,
 * « 3 pièces prêtes ») ; en arabe, le nom suit le total (« 3 من 8 وثائق », « 3 من 12 وثيقة »).
 */
internal fun piecesPretes(pretes: Int, total: Int, langue: LangueApp): String = when {
    langue == LangueApp.FR -> if (pretes <= 1) "$pretes pièce prête sur $total" else "$pretes pièces prêtes sur $total"
    total in 2..10 -> "$pretes من $total وثائق جاهزة"
    else -> "$pretes من $total وثيقة جاهزة"
}

private val IMMEDIAT = Regex("""في الحين|حيني|حينية|فوري|immédiat|sur place|instantané""", RegexOption.IGNORE_CASE)
private val NOMBRE_UNITE = Regex("""(\d+)\s*(\p{L}+)""")
private val UN_JOUR = Regex("""يوم واحد|يوما واحدا""")

/** Reconnaît le délai sans ambiguïté, sinon `null` (« غير محددة », « لكل ادارة جهوية اجال خاصة… »). */
internal fun duree(texte: String): Duree? {
    val t = texte.trim()
    if (t.isEmpty()) return null
    NOMBRE_UNITE.find(t)?.let { m ->
        val unite = unite(m.groupValues[2]) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        return Duree(n, unite)
    }
    if (UN_JOUR.containsMatchIn(t)) return Duree(1, Unite.JOUR)
    if (IMMEDIAT.containsMatchIn(t)) return Duree(0, Unite.IMMEDIAT)
    return null
}

private fun unite(mot: String): Unite? = when (mot.lowercase().removePrefix("ال")) {
    "ساعة", "ساعات", "heure", "heures" -> Unite.HEURE
    "يوم", "يوما", "أيام", "ايام", "jour", "jours" -> Unite.JOUR
    "أسبوع", "اسبوع", "أسابيع", "اسابيع", "semaine", "semaines" -> Unite.SEMAINE
    "شهر", "شهرا", "أشهر", "اشهر", "mois" -> Unite.MOIS
    else -> null
}

internal fun ecrire(d: Duree, langue: LangueApp): String {
    if (d.unite == Unite.IMMEDIAT) return if (langue == LangueApp.FR) "immédiat" else "في الحين"
    val n = d.nombre
    return if (langue == LangueApp.FR) {
        val mot = when (d.unite) {
            Unite.HEURE -> "heure"
            Unite.JOUR -> "jour"
            Unite.SEMAINE -> "semaine"
            else -> "mois"
        }
        if (n == 1 || mot == "mois") "$n $mot" else "$n ${mot}s"
    } else {
        val (un, deux, plusieurs) = when (d.unite) {
            Unite.HEURE -> Triple("ساعة", "ساعتين", "ساعات")
            Unite.JOUR -> Triple("يوم", "يومين", "أيام")
            Unite.SEMAINE -> Triple("أسبوع", "أسبوعين", "أسابيع")
            else -> Triple("شهر", "شهرين", "أشهر")
        }
        when {
            n == 1 -> "$un واحد"
            n == 2 -> deux
            n in 3..10 -> "$n $plusieurs"
            else -> "$n $un"
        }
    }
}

/** La première ligne d'un texte, coupée proprement si elle est longue ; `null` si le texte est vide. */
internal fun premiereLigne(texte: String): String? {
    // Le tiret ou la puce de liste de la source est retiré : la carte met déjà sa puce.
    val ligne = texte.lineSequence().map { it.trim().trimStart('-', '–', '•', '*', ' ') }.firstOrNull { it.isNotEmpty() } ?: return null
    if (ligne.length <= LONGUEUR_LIGNE) return ligne
    val coupe = ligne.take(LONGUEUR_LIGNE).substringBeforeLast(' ').ifEmpty { ligne.take(LONGUEUR_LIGNE) }
    return coupe.trimEnd(',', '،', ':', ';', ' ') + " …"
}
