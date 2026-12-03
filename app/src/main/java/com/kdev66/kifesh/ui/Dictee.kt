package com.kdev66.kifesh.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Langue de la dictée (PRD § 3.1) : darija ou arabe d'abord en `ar-TN`, l'arabe générique si le service ne l'a pas. */
enum class LangueDictee(val codes: List<String>) {
    ARABE(listOf("ar-TN", "ar")),
    FRANCAIS(listOf("fr-FR")),
}

/**
 * Dictée par le `SpeechRecognizer` du téléphone (PRD § 5.2, entrée ; étape 6). Le texte reconnu remplace la question,
 * qui reste modifiable avant d'être cherchée. À utiliser sur le fil principal (exigence d'Android).
 */
class Dictee(private val context: Context, private val surTexte: (String, Boolean) -> Unit) {

    var ecoute by mutableStateOf(false)
        private set
    /** Dernière langue choisie, gardée ; la première fois, celle du téléphone (français ou, sinon, arabe). */
    var langue by mutableStateOf(langueGardee(context))
        private set

    /** Dernière erreur, à afficher ; `null` s'il n'y en a pas. */
    var erreur by mutableStateOf<Int?>(null)
        private set

    val disponible: Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    private var reconnaisseur: SpeechRecognizer? = null
    private var essai = 0 // indice dans langue.codes
    private var pret = false // le service a ouvert le micro : il a donc accepté la langue

    fun demarrer(choisie: LangueDictee = langue) {
        if (!disponible) return
        arreter()
        garderLangue(choisie)
        essai = 0
        erreur = null
        lancer()
    }

    /** Change la langue ; pendant une écoute, elle reprend dans la nouvelle langue. */
    fun choisirLangue(choisie: LangueDictee) {
        if (ecoute) demarrer(choisie) else garderLangue(choisie)
    }

    private fun garderLangue(choisie: LangueDictee) {
        if (choisie == langue) return
        // Le service de Google peut garder la langue de la session annulée : un reconnaisseur neuf.
        reconnaisseur?.destroy()
        reconnaisseur = null
        langue = choisie
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(CLE_LANGUE, choisie.name).apply()
    }

    private fun lancer() {
        val code = langue.codes[essai]
        val r = reconnaisseur ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(ecouteur)
            reconnaisseur = it
        }
        val intention = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, code)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, code)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        ecoute = true
        pret = false
        Log.w(TAG, "dictée en $code")
        r.startListening(intention)
    }

    /** Arrête l'écoute ; le service livre alors ce qu'il a déjà reconnu. */
    fun finir() {
        reconnaisseur?.stopListening()
    }

    fun arreter() {
        reconnaisseur?.cancel()
        ecoute = false
    }

    fun effacerErreur() {
        erreur = null
    }

    fun signalerMicroRefuse() {
        erreur = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
    }

    fun liberer() {
        reconnaisseur?.destroy()
        reconnaisseur = null
        ecoute = false
    }

    private val ecouteur = object : RecognitionListener {
        override fun onResults(resultats: Bundle?) {
            ecoute = false
            texte(resultats)?.let { surTexte(it, true) } ?: run { erreur = SpeechRecognizer.ERROR_NO_MATCH }
        }

        override fun onPartialResults(partiels: Bundle?) {
            texte(partiels)?.let { surTexte(it, false) }
        }

        override fun onError(code: Int) {
            Log.w(TAG, "dictée en ${langue.codes[essai]} : erreur $code")
            // `ar-TN` refusé par le service (Android 12+ le dit ; avant, « client » ou « serveur » avant même d'ouvrir
            // le micro) : essayer `ar`. Après l'ouverture du micro, « client » vient de « J'ai fini » sans parole.
            val langueRefusee = code == ERREUR_LANGUE_NON_GEREE || code == ERREUR_LANGUE_INDISPONIBLE ||
                (!pret && essai == 0 && (code == SpeechRecognizer.ERROR_CLIENT || code == SpeechRecognizer.ERROR_SERVER))
            if (langueRefusee && essai + 1 < langue.codes.size) {
                essai++
                lancer()
                return
            }
            ecoute = false
            erreur = code
        }

        override fun onReadyForSpeech(params: Bundle?) {
            pret = true
        }
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun texte(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        private const val TAG = "KifeshDictee" // en avertissement : MIUI masque les journaux d'information des apps
        private const val PREFERENCES = "dictee"
        private const val CLE_LANGUE = "langue"

        /**
         * La langue de l'interface vient de changer : la dictée la suit (darija/arabe ou français). Les pastilles sous
         * le micro restent pour dicter dans l'autre langue.
         */
        fun suivreInterface(context: Context, langue: LangueApp) {
            val dictee = if (langue == LangueApp.FR) LangueDictee.FRANCAIS else LangueDictee.ARABE
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(CLE_LANGUE, dictee.name).apply()
        }

        private fun langueGardee(context: Context): LangueDictee {
            val gardee = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(CLE_LANGUE, null)
            return LangueDictee.entries.firstOrNull { it.name == gardee }
                ?: if (context.resources.configuration.locales[0].language == "fr") LangueDictee.FRANCAIS else LangueDictee.ARABE
        }
        // SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED et ERROR_LANGUAGE_UNAVAILABLE (API 31), valeurs fixes.
        private const val ERREUR_LANGUE_NON_GEREE = 12
        private const val ERREUR_LANGUE_INDISPONIBLE = 13
    }
}

/**
 * Une [Dictee] liée à l'écran : libérée quand il disparaît. [surTexte] reçoit le texte et s'il est définitif.
 * Recréée quand la langue de l'interface change, pour reprendre la langue de dictée qui la suit.
 */
@Composable
fun rememberDictee(langue: LangueApp, surTexte: (String, Boolean) -> Unit): Dictee {
    val contexte = LocalContext.current
    val rappel by rememberUpdatedState(surTexte)
    val dictee = remember(langue) { Dictee(contexte) { t, fin -> rappel(t, fin) } }
    DisposableEffect(dictee) { onDispose { dictee.liberer() } }
    return dictee
}
