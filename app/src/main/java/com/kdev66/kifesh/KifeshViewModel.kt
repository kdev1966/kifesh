package com.kdev66.kifesh

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.BaseLivree
import com.kdev66.kifesh.donnees.DepotFiches
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.LecteurAndroid
import com.kdev66.kifesh.recherche.Cas
import com.kdev66.kifesh.recherche.Lieu
import com.kdev66.kifesh.recherche.Recherche
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** État de l'app : base, recherche, fiche ouverte. SQLite et la recherche tournent hors du fil principal. */
class KifeshViewModel(application: Application) : AndroidViewModel(application) {

    var chargement by mutableStateOf(true)
        private set
    var erreur by mutableStateOf<String?>(null)
        private set
    var question by mutableStateOf("")

    /** `null` tant qu'aucune recherche n'a été lancée. */
    var resultats by mutableStateOf<List<Apercu>?>(null)
        private set
    var fiche by mutableStateOf<Fiche?>(null)
        private set

    private val preferences = application.getSharedPreferences("kifesh", Context.MODE_PRIVATE)

    /** Où est la personne ; `null` = pas encore dit. Gardé d'une session à l'autre. */
    var lieu by mutableStateOf(preferences.getString(CLE_LIEU, null)?.let { code -> Lieu.entries.find { it.code == code } })
        private set

    /** Les candidates mêlent fiches « en Tunisie » et « à l'étranger » : demander le lieu (PRD § 5.2). */
    var lieuAPreciser by mutableStateOf(false)
        private set

    /** Cas choisi pour la question en cours (première fois, renouvellement, perte) ; oublié à la question suivante. */
    var cas by mutableStateOf<Cas?>(null)
        private set

    /** Cas proposés pour la question en cours ; vide si la question ne se pose pas. */
    var casProposes by mutableStateOf<List<Cas>>(emptyList())
        private set

    private var base: SQLiteDatabase? = null
    private var recherche: Recherche? = null
    private var depot: DepotFiches? = null
    private var tache: Job? = null

    init {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val ouverte = BaseLivree.ouvrir(getApplication())
                    val lecteur = LecteurAndroid(ouverte)
                    base = ouverte
                    depot = DepotFiches(lecteur)
                    recherche = Recherche(lecteur)
                }
            } catch (e: Exception) {
                Log.e(TAG, "ouverture de la base", e)
                erreur = e.message ?: e.javaClass.simpleName
            } finally {
                chargement = false
            }
        }
    }

    /** Nouvelle question : le cas choisi pour la précédente ne vaut plus. */
    fun chercher() {
        cas = null
        casProposes = emptyList()
        relancer()
    }

    private fun relancer() {
        val r = recherche ?: return
        val d = depot ?: return
        val texte = question.trim()
        if (texte.isEmpty()) return
        tache?.cancel()
        tache = viewModelScope.launch {
            val choisi = cas
            val (apercus, resultatBrut, aOuvrir) = withContext(Dispatchers.Default) {
                val debut = System.nanoTime()
                val resultat = r.chercher(texte, lieu, cas)
                val ids = resultat.candidats.map { it.id }
                val parId = d.apercus(ids)
                if (BuildConfig.DEBUG) {
                    val ms = (System.nanoTime() - debut) / 1_000_000
                    Log.d(TAG, "« $texte » ${ms} ms, évident=${resultat.evident} " +
                        resultat.candidats.joinToString { "${it.id}=%.1f".format(it.score) })
                }
                Triple(ids.mapNotNull(parId::get), resultat, if (resultat.evident) d.fiche(ids.first()) else null)
            }
            lieuAPreciser = resultatBrut.lieuAPreciser
            if (choisi == null) casProposes = resultatBrut.casAPreciser
            resultats = apercus
            if (aOuvrir != null) fiche = aOuvrir
        }
    }

    /** Choisit le lieu (ou l'efface avec `null`), le garde, et relance la recherche en cours. */
    fun choisirLieu(choix: Lieu?) {
        lieu = choix
        preferences.edit().putString(CLE_LIEU, choix?.code).apply()
        if (resultats != null) relancer()
    }

    /** Choisit le cas pour la question en cours (ou l'efface avec `null`) et relance la recherche. */
    fun choisirCas(choix: Cas?) {
        cas = choix
        relancer()
    }

    fun ouvrir(id: String) {
        val d = depot ?: return
        viewModelScope.launch { fiche = withContext(Dispatchers.IO) { d.fiche(id) } }
    }

    fun fermerFiche() {
        fiche = null
    }

    override fun onCleared() {
        base?.close()
    }

    private companion object {
        const val TAG = "Kifesh"
        const val CLE_LIEU = "lieu"
    }
}
