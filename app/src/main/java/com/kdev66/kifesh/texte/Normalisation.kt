package com.kdev66.kifesh.texte

import java.text.Normalizer

/**
 * Portage Kotlin de la normalisation du seeder (`seeder/src/kifesh_seeder/normalisation.py`, PRD § 5.1), elle-même
 * fondée sur darija-core (`normalize` niveau STANDARD et `to_arabic`).
 *
 * L'app et le seeder doivent produire exactement le même texte, sinon une question ne retrouve plus les fiches
 * indexées. Le test `NormalisationTest` rejoue les cas générés par le seeder (`kifesh-cas-normalisation`).
 *
 * Le texte est parcouru par points de code, comme les chaînes Python, et les classes de caractères (`\s`, `\w`,
 * `isalpha`) reproduisent celles de Python, pas celles de Java.
 */
object Normalisation {

    /** Arabe et darija : niveau STANDARD de darija-core, sans toucher au lexique dialectal, puis ڨ → ق (propre à Kifesh). */
    fun normaliserArabe(texte: String): String {
        val nfkc = Normalizer.normalize(texte, Normalizer.Form.NFKC)
        val sortie = StringBuilder(nfkc.length)
        nfkc.codePoints().forEach { cp ->
            when {
                cp == TATWEEL || estDiacritique(cp) -> Unit
                cp in 0x0660..0x0669 -> sortie.append('0' + (cp - 0x0660))
                cp in 0x06F0..0x06F9 -> sortie.append('0' + (cp - 0x06F0))
                else -> sortie.appendCodePoint(unifier(cp))
            }
        }
        return reduireEspaces(sortie.toString())
    }

    /** Français : minuscules (comme `casefold`), sans accents, espaces réduits. */
    fun normaliserFrancais(texte: String): String {
        val minuscules = StringBuilder(texte.length)
        texte.codePoints().forEach { cp ->
            if (cp == 'ß'.code || cp == 'ẞ'.code) minuscules.append("ss") else minuscules.appendCodePoint(Character.toLowerCase(cp))
        }
        val decompose = Normalizer.normalize(minuscules, Normalizer.Form.NFD)
        val sansAccents = StringBuilder(decompose.length)
        decompose.codePoints().forEach { cp -> if (!estCombinant(cp)) sansAccents.appendCodePoint(cp) }
        return decouper(sansAccents.toString()).joinToString(" ")
    }

    /**
     * Arabizi → arabe, comme `darija.to_arabic` : clés de plusieurs caractères d'abord (digrammes, voyelles longues),
     * puis `a`, `e`, `o` brèves supprimées entre deux consonnes, puis lettres simples.
     */
    fun versArabe(texte: String): String {
        val original = texte.codePoints().toArray()
        val bas = IntArray(original.size) { Character.toLowerCase(original[it]) }
        val sortie = StringBuilder()
        var i = 0
        while (i < bas.size) {
            val cle = CLES_MULTIPLES.firstOrNull { commencePar(bas, i, it) }
            if (cle != null) {
                sortie.append(ARABIZI_VERS_ARABE.getValue(cle))
                i += cle.length
                continue
            }
            val c = bas[i]
            when {
                c in VOYELLES_BREVES && estVoyelleBreve(bas, i) -> Unit
                c == 'e'.code -> if (i == 0 || !estAlphanumerique(bas[i - 1])) sortie.append('ا')
                c < 0x10000 && ARABIZI_VERS_ARABE.containsKey(c.toChar().toString()) ->
                    sortie.append(ARABIZI_VERS_ARABE.getValue(c.toChar().toString()))
                else -> sortie.appendCodePoint(original[i])
            }
            i++
        }
        return sortie.toString()
    }

    /**
     * Les formes normalisées d'une question, à chercher toutes. En lettres arabes : une seule forme. En lettres
     * latines, la langue n'est pas devinée : lecture française et transcription en arabe.
     */
    fun variantesQuestion(texte: String): List<String> {
        var arabes = 0
        var latines = 0
        texte.codePoints().forEach { cp ->
            if (cp in 0x0600..0x06FF || cp in 0x0750..0x077F) arabes++
            if (cp in 'A'.code..'Z'.code || cp in 'a'.code..'z'.code) latines++
        }
        if (arabes >= latines) return listOf(normaliserArabe(texte))
        val francais = normaliserFrancais(texte)
        val arabe = normaliserArabe(versArabe(texte))
        return if (arabe.isNotEmpty() && arabe != francais) listOf(francais, arabe) else listOf(francais)
    }

    /** Texte indexé par FTS4 (tokenizer `simple`) : chaque mot normalisé selon son écriture, ponctuation retirée. */
    fun texteFts(texte: String): String {
        val mots = mutableListOf<String>()
        for (brut in decouper(normaliserArabe(texte))) {
            val mot = if (brut.codePoints().anyMatch(::estLatin)) normaliserFrancais(brut) else brut
            val propre = StringBuilder(mot.length)
            mot.codePoints().forEach { cp -> if (estCaractereDeMot(cp)) propre.appendCodePoint(cp) else propre.append(' ') }
            mots += decouper(propre.toString())
        }
        return mots.joinToString(" ")
    }

    // --- darija.normalize -------------------------------------------------------------------------------------

    private const val TATWEEL = 0x0640

    /** `[ً-ٰٟۖ-ۭ]` de darija-core : U+064B..U+065F, alef suscrit U+0670, signes coraniques. */
    private fun estDiacritique(cp: Int) = cp in 0x064B..0x065F || cp == 0x0670 || cp in 0x06D6..0x06ED

    /**
     * `أ إ آ ٱ` → `ا`, `ى` → `ي`, `ة` → `ه`, `ؤ` → `و`, `ئ` → `ي` (darija-core), et `ڨ` → `ق` : le « g » tunisien
     * s'écrit des deux façons (`_UNIFICATIONS_KIFESH` du seeder, appliquée après darija-core).
     */
    private fun unifier(cp: Int): Int = when (cp) {
        0x06A8 -> 0x0642
        0x0625, 0x0623, 0x0622, 0x0671 -> 0x0627
        0x0649 -> 0x064A
        0x0629 -> 0x0647
        0x0624 -> 0x0648
        0x0626 -> 0x064A
        else -> cp
    }

    // --- darija.to_arabic -------------------------------------------------------------------------------------

    private val ARABIZI_VERS_ARABE: Map<String, String> = linkedMapOf(
        "3'" to "غ", "7'" to "خ", "6'" to "ظ", "9'" to "ظ", "2'" to "ء",
        "2" to "ء", "3" to "ع", "4" to "ذ", "5" to "خ", "6" to "ط", "7" to "ح", "8" to "غ", "9" to "ق",
        "sch" to "ش",
        "ch" to "ش", "sh" to "ش", "kh" to "خ", "gh" to "غ", "th" to "ث", "dh" to "ذ",
        "ph" to "ف", "ou" to "و", "aa" to "ا", "ee" to "ي", "ii" to "ي", "oo" to "و", "ss" to "س",
        "a" to "ا", "b" to "ب", "c" to "ك", "d" to "د", "f" to "ف", "g" to "ڨ", "h" to "ه",
        "i" to "ي", "j" to "ج", "k" to "ك", "l" to "ل", "m" to "م", "n" to "ن", "o" to "و",
        "p" to "ب", "q" to "ق", "r" to "ر", "s" to "س", "t" to "ت", "u" to "و", "v" to "ڥ",
        "w" to "و", "x" to "كس", "y" to "ي", "z" to "ز",
    )

    /** Clés d'au moins deux caractères, les plus longues d'abord (tri stable, comme en Python). */
    private val CLES_MULTIPLES = ARABIZI_VERS_ARABE.keys.filter { it.length > 1 }.sortedByDescending { it.length }

    private val VOYELLES_BREVES = setOf('a'.code, 'e'.code, 'o'.code)
    private val VOYELLES_LATINES = setOf('a'.code, 'e'.code, 'i'.code, 'o'.code, 'u'.code)
    private val CHIFFRES_LETTRES = ('2'..'9').map { it.code }.toSet()

    private fun commencePar(texte: IntArray, debut: Int, cle: String): Boolean {
        if (debut + cle.length > texte.size) return false
        return cle.indices.all { texte[debut + it] == cle[it].code }
    }

    private fun estConsonne(cp: Int) = (estLettre(cp) && cp !in VOYELLES_LATINES) || cp in CHIFFRES_LETTRES

    private fun estVoyelleBreve(texte: IntArray, i: Int): Boolean {
        if (i == 0 || i + 1 >= texte.size) return false
        return estConsonne(texte[i - 1]) && estConsonne(texte[i + 1])
    }

    // --- Classes de caractères de Python -------------------------------------------------------------------------

    /** `str.isalpha` : catégories Lu, Ll, Lt, Lm, Lo. */
    private fun estLettre(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.UPPERCASE_LETTER.toInt(), Character.LOWERCASE_LETTER.toInt(), Character.TITLECASE_LETTER.toInt(),
        Character.MODIFIER_LETTER.toInt(), Character.OTHER_LETTER.toInt() -> true
        else -> false
    }

    /** `str.isalnum` : lettre ou nombre (Nd, Nl, No). */
    private fun estAlphanumerique(cp: Int): Boolean = estLettre(cp) || when (Character.getType(cp)) {
        Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
        else -> false
    }

    /** `\w` des expressions régulières Python : alphanumérique ou `_` (les marques combinantes n'en sont pas). */
    private fun estCaractereDeMot(cp: Int) = cp == '_'.code || estAlphanumerique(cp)

    /** `[A-Za-zÀ-ÿ]` de `texte_fts`. */
    private fun estLatin(cp: Int) = cp in 'A'.code..'Z'.code || cp in 'a'.code..'z'.code || cp in 0xC0..0xFF

    /** `unicodedata.combining(c) != 0`, approché par les marques non espacées et englobantes. */
    private fun estCombinant(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    /** `str.isspace` de Python. */
    private fun estEspace(cp: Int): Boolean =
        cp in 0x09..0x0D || cp in 0x1C..0x20 || cp == 0x85 || cp == 0xA0 || cp == 0x1680 || cp in 0x2000..0x200A ||
            cp == 0x2028 || cp == 0x2029 || cp == 0x202F || cp == 0x205F || cp == 0x3000

    /** `str.split()` sans argument. */
    private fun decouper(texte: String): List<String> {
        val mots = mutableListOf<String>()
        val mot = StringBuilder()
        texte.codePoints().forEach { cp ->
            if (estEspace(cp)) {
                if (mot.isNotEmpty()) mots += mot.toString().also { mot.setLength(0) }
            } else {
                mot.appendCodePoint(cp)
            }
        }
        if (mot.isNotEmpty()) mots += mot.toString()
        return mots
    }

    /** `re.sub(r"\s+", " ", t).strip()`. */
    private fun reduireEspaces(texte: String) = decouper(texte).joinToString(" ")
}
