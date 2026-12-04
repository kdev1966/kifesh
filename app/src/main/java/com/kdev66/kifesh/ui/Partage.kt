package com.kdev66.kifesh.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.Sections
import java.net.URLEncoder

/**
 * Partager une fiche (WhatsApp, Messenger, SMS…) et signaler une erreur. Les textes sont construits ici, sans Android,
 * pour être testés ; les fonctions du bas ne font que lancer l'application choisie.
 */
object Partage {
    /** Adresse publique des signalements (choisie le 04/12/2026), aussi dans la politique de confidentialité. */
    const val ADRESSE_SIGNALEMENT = "kaabaoui.othman@gmail.com"

    /** WhatsApp et WhatsApp Business, déclarés dans `<queries>` du manifeste. */
    val PAQUETS_WHATSAPP = listOf("com.whatsapp", "com.whatsapp.w4b")

    private const val LIEU_MAX = 280

    /**
     * Le message partagé, dans la langue affichée de la fiche : titre, pièces (cochées ou non si la personne suit un
     * dossier), lieu, délai, frais, lien officiel. Le texte officiel n'est pas réécrit ; un lieu très long (des
     * centaines de bureaux) est coupé.
     */
    fun texte(fiche: Fiche, sections: Sections, francais: Boolean, coches: Set<Int>? = null): String = buildString {
        val titre = if (francais) fiche.titreFr ?: fiche.titreAr else fiche.titreAr
        appendLine("📋 $titre")
        if (sections.documents.isNotEmpty()) {
            appendLine()
            appendLine(if (francais) "Pièces à fournir :" else "الوثائق المطلوبة:")
            sections.documents.forEachIndexed { i, piece ->
                val marque = when {
                    coches == null -> "${i + 1}."
                    i in coches -> "✅"
                    else -> "⬜"
                }
                appendLine("$marque ${piece.trim().replace("\n", "\n   ")}")
            }
        }
        val lieu = sections.lieu.trim()
        if (lieu.isNotEmpty()) {
            appendLine()
            val court = if (lieu.length > LIEU_MAX) lieu.take(LIEU_MAX).trimEnd() + " …" else lieu
            appendLine((if (francais) "📍 Où : " else "📍 وين: ") + court)
        }
        if (sections.delai.isNotBlank()) appendLine((if (francais) "⏱ Délai : " else "⏱ الآجال: ") + sections.delai.trim())
        if (sections.frais.isNotBlank()) appendLine((if (francais) "💰 Frais : " else "💰 المعاليم: ") + sections.frais.trim())
        appendLine()
        appendLine((if (francais) "Texte officiel : " else "النص الرسمي: ") + fiche.sourceUrl)
        append(if (francais) "— Envoyé avec Kifesh (à vérifier auprès de l'administration)" else "— من تطبيقة Kifesh (تثبّت ديما من الإدارة)")
    }

    /** Objet et corps de l'e-mail de signalement : de quoi retrouver la fiche, et la place pour décrire l'erreur. */
    fun signalement(fiche: Fiche, version: String, interfaceFr: Boolean): Pair<String, String> {
        val objet = "Kifesh : erreur dans la fiche ${fiche.id}"
        val corps = buildString {
            appendLine(if (interfaceFr) "Qu'est-ce qui est faux ou manque dans cette fiche ?" else "شنوّة الغلطة ولا الناقص في البطاقة هاذي؟")
            appendLine()
            appendLine()
            appendLine("—")
            appendLine("Fiche : ${fiche.id}")
            appendLine("Titre : ${fiche.titreAr}")
            fiche.titreFr?.let { appendLine("Titre FR : $it") }
            appendLine("Source : ${fiche.sourceUrl}")
            appendLine("Version de Kifesh : $version")
        }
        return objet to corps
    }

    /** `mailto:` avec objet et corps encodés (RFC 6068) : les clients de messagerie le lisent tous. */
    fun lienCourriel(objet: String, corps: String): String =
        "mailto:$ADRESSE_SIGNALEMENT?subject=${encoder(objet)}&body=${encoder(corps)}"

    private fun encoder(texte: String) = URLEncoder.encode(texte, "UTF-8").replace("+", "%20") // forme à nom de jeu : la forme Charset date d’Android 13

    fun whatsappInstalle(contexte: Context): String? = PAQUETS_WHATSAPP.firstOrNull { paquet ->
        try {
            contexte.packageManager.getPackageInfo(paquet, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Envoie [texte] à [paquet] (WhatsApp) ou, sans paquet, par le menu de partage d'Android. */
    fun envoyer(contexte: Context, texte: String, titreMenu: String, paquet: String? = null) {
        val envoi = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texte)
        try {
            if (paquet != null) contexte.startActivity(envoi.setPackage(paquet))
            else contexte.startActivity(Intent.createChooser(envoi, titreMenu))
        } catch (_: ActivityNotFoundException) {
            if (paquet != null) envoyer(contexte, texte, titreMenu)
        }
    }

    /** Ouvre la messagerie sur un e-mail prêt à envoyer ; `false` si le téléphone n'en a aucune. */
    fun signaler(contexte: Context, objet: String, corps: String): Boolean = try {
        contexte.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse(lienCourriel(objet, corps))))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
