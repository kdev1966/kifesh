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
import com.kdev66.kifesh.llm.EmbeddingService
import com.kdev66.kifesh.llm.EtatTelechargement
import com.kdev66.kifesh.llm.ModeleSens
import com.kdev66.kifesh.llm.TelechargementModele
import com.kdev66.kifesh.recherche.Cas
import com.kdev66.kifesh.recherche.Lieu
import com.kdev66.kifesh.recherche.Recherche
import com.kdev66.kifesh.recherche.Sens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * État de l'app : base, recherche, fiche ouverte, modèle de sens. SQLite, la recherche et le calcul des vecteurs tournent
 * hors du fil principal.
 */
class KifeshViewModel(application: Application) : AndroidViewModel(application) {

    var chargement by mutableStateOf(true)
        private set
    var erreur by mutableStateOf<String?>(null)
        private set
    var question by mutableStateOf("")
        private set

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

    /** Le fichier d'EmbeddingGemma est là (téléchargé et vérifié). */
    var modelePresent by mutableStateOf(ModeleSens.fichier(application).isFile)
        private set
    var telechargement by mutableStateOf(EtatTelechargement())
        private set

    /** La personne a répondu « plus tard » : la proposition devient un simple lien. */
    var propositionModeleMasquee by mutableStateOf(preferences.getBoolean(CLE_MODELE_PLUS_TARD, false))
        private set

    private val embeddings = EmbeddingService({ ModeleSens.fichier(application) }, viewModelScope)

    /** La base livrée a des vecteurs du même modèle que celui du téléphone. */
    private var sensUtilisable = false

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
                    val sens = Sens(lecteur)
                    sensUtilisable = sens.modele == ModeleSens.IDENTIFIANT
                    if (!sensUtilisable) Log.w(TAG, "vecteurs de la base : ${sens.modele}, modèle attendu ${ModeleSens.IDENTIFIANT}")
                    recherche = Recherche(lecteur, sens = sens.takeIf { sensUtilisable })
                }
            } catch (e: Exception) {
                Log.e(TAG, "ouverture de la base", e)
                erreur = e.message ?: e.javaClass.simpleName
            } finally {
                chargement = false
            }
        }
        viewModelScope.launch {
            TelechargementModele.etat(application).collect { etat ->
                telechargement = etat
                if (!etat.enCours) modelePresent = ModeleSens.fichier(application).isFile
            }
        }
    }

    fun changerQuestion(texte: String) {
        question = texte
        // Le modèle se charge pendant que la personne écrit (≈ 2 s sur le Redmi Note 8).
        if (sensUtilisable && modelePresent && !embeddings.estCharge && texte.isNotBlank()) {
            viewModelScope.launch {
                try {
                    embeddings.prechauffer()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "chargement du modèle de sens", e)
                }
            }
        }
    }

    /** Lance le téléchargement d'EmbeddingGemma : Wi-Fi seulement, sauf si la personne accepte les données mobiles. */
    fun telechargerModele(donneesMobiles: Boolean) {
        TelechargementModele.lancer(getApplication(), donneesMobiles)
    }

    fun annulerTelechargement() {
        TelechargementModele.annuler(getApplication())
    }

    fun masquerPropositionModele() {
        propositionModeleMasquee = true
        preferences.edit().putBoolean(CLE_MODELE_PLUS_TARD, true).apply()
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
            val vecteur = vecteurQuestion(texte)
            val (apercus, resultatBrut, aOuvrir) = withContext(Dispatchers.Default) {
                val debut = System.nanoTime()
                val resultat = r.chercher(texte, lieu, cas, vecteur = vecteur)
                val ids = resultat.candidats.map { it.id }
                val parId = d.apercus(ids)
                if (BuildConfig.DEBUG) {
                    val ms = (System.nanoTime() - debut) / 1_000_000
                    Log.d(TAG, "« $texte » ${ms} ms, sens=${vecteur != null}, évident=${resultat.evident} " +
                        resultat.candidats.joinToString { c -> "${c.id}=%.1f".format(c.score) + (c.sens?.let { " (%.2f)".format(it) } ?: "") })
                }
                Triple(ids.mapNotNull(parId::get), resultat, if (resultat.evident) d.fiche(ids.first()) else null)
            }
            lieuAPreciser = resultatBrut.lieuAPreciser
            if (choisi == null) casProposes = resultatBrut.casAPreciser
            resultats = apercus
            if (aOuvrir != null) fiche = aOuvrir
        }
    }

    /** Vecteur de la question si le modèle de sens est là ; sinon (ou en cas d'échec) la recherche se fait par les mots. */
    private suspend fun vecteurQuestion(texte: String): FloatArray? {
        if (!sensUtilisable || !modelePresent) return null
        return try {
            embeddings.vectoriserQuestion(texte).also { v ->
                if (BuildConfig.DEBUG) Log.d(TAG, "vecteur de la question : ${v.tokens} tokens, ${v.ms} ms")
            }.valeurs
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "vecteur de la question", e)
            null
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
        const val CLE_MODELE_PLUS_TARD = "modele_plus_tard"
    }
}
