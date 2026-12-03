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

/**
 * Langue de la dictée (PRD § 3.1), celle de l'interface : en arabe, darija ou arabe d'abord en `ar-TN`, l'arabe
 * générique si le service ne l'a pas ; en français, le français. La reconnaissance d'Android ne détecte pas la langue
 * parlée avant Android 14 : il n'y a donc pas de choix à faire sous le micro.
 */
private fun codesDictee(langue: LangueApp): List<String> =
    if (langue == LangueApp.FR) listOf("fr-FR") else listOf("ar-TN", "ar")

/**
 * Dictée par le `SpeechRecognizer` du téléphone (PRD § 5.2, entrée ; étape 6). Le texte reconnu remplace la question,
 * qui reste modifiable avant d'être cherchée. À utiliser sur le fil principal (exigence d'Android).
 */
class Dictee(private val context: Context, langue: LangueApp, private val surTexte: (String, Boolean) -> Unit) {

    var ecoute by mutableStateOf(false)
        private set
    private val codes = codesDictee(langue)

    /** Dernière erreur, à afficher ; `null` s'il n'y en a pas. */
    var erreur by mutableStateOf<Int?>(null)
        private set

    val disponible: Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    private var reconnaisseur: SpeechRecognizer? = null
    private var essai = 0 // indice dans codes
    private var pret = false // le service a ouvert le micro : il a donc accepté la langue

    fun demarrer() {
        if (!disponible) return
        arreter()
        essai = 0
        erreur = null
        lancer()
    }

    private fun lancer() {
        val code = codes[essai]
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
            Log.w(TAG, "dictée en ${codes[essai]} : erreur $code")
            // `ar-TN` refusé par le service (Android 12+ le dit ; avant, « client » ou « serveur » avant même d'ouvrir
            // le micro) : essayer `ar`. Après l'ouverture du micro, « client » vient de « J'ai fini » sans parole.
            val langueRefusee = code == ERREUR_LANGUE_NON_GEREE || code == ERREUR_LANGUE_INDISPONIBLE ||
                (!pret && essai == 0 && (code == SpeechRecognizer.ERROR_CLIENT || code == SpeechRecognizer.ERROR_SERVER))
            if (langueRefusee && essai + 1 < codes.size) {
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
        // SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED et ERROR_LANGUAGE_UNAVAILABLE (API 31), valeurs fixes.
        private const val ERREUR_LANGUE_NON_GEREE = 12
        private const val ERREUR_LANGUE_INDISPONIBLE = 13
    }
}

/**
 * Une [Dictee] liée à l'écran : libérée quand il disparaît. [surTexte] reçoit le texte et s'il est définitif.
 * Recréée quand la langue de l'interface change : la dictée se fait dans cette langue.
 */
@Composable
fun rememberDictee(langue: LangueApp, surTexte: (String, Boolean) -> Unit): Dictee {
    val contexte = LocalContext.current
    val rappel by rememberUpdatedState(surTexte)
    val dictee = remember(langue) { Dictee(contexte, langue) { t, fin -> rappel(t, fin) } }
    DisposableEffect(dictee) { onDispose { dictee.liberer() } }
    return dictee
}
