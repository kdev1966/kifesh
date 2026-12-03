package com.kdev66.kifesh

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kdev66.kifesh.dalil.FicheDalil
import com.kdev66.kifesh.dalil.RafraichissementDalil
import com.kdev66.kifesh.dalil.RechercheEnAttente
import com.kdev66.kifesh.dalil.Reseau
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.BilanDalil
import com.kdev66.kifesh.donnees.Dossier
import com.kdev66.kifesh.donnees.Dossiers
import com.kdev66.kifesh.donnees.Entrepot
import com.kdev66.kifesh.donnees.EtatDonnees
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.llm.EtatTelechargement
import com.kdev66.kifesh.llm.ModeleSens
import com.kdev66.kifesh.llm.TelechargementModele
import com.kdev66.kifesh.recherche.Cas
import com.kdev66.kifesh.recherche.Lieu
import com.kdev66.kifesh.recherche.Recherche
import com.kdev66.kifesh.ui.LangueApp
import com.kdev66.kifesh.ui.Raccourcis
import com.kdev66.kifesh.ui.Resume
import com.kdev66.kifesh.ui.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ce que l'écran propose pour Dalil après une recherche locale (PRD § 6). */
sealed interface EtatDalil {
    data object Rien : EtatDalil

    /** Bouton « chercher sur Dalil » ; [donneesMobiles] : la personne doit accepter d'utiliser ses données. */
    data class Proposer(val donneesMobiles: Boolean) : EtatDalil

    /** Hors ligne : bouton pour garder la question jusqu'au prochain Wi-Fi. */
    data object ProposerGarder : EtatDalil
    data object EnCours : EtatDalil
    /** Fiches trouvées sur Dalil, chacune avec son public (`tunisie`, `etranger` ou `tous`). */
    data class Resultats(val fiches: List<Pair<FicheDalil, String>>) : EtatDalil
    data object Aucun : EtatDalil
    data class Erreur(val message: String) : EtatDalil

    /** La question est gardée : elle sera cherchée au prochain Wi-Fi. */
    data object Gardee : EtatDalil
}

/** Une démarche essentielle de l'accueil, avec ses chiffres clés. */
data class Essentielle(val apercu: Apercu, val resume: Resume)

/** Vérification sur dalil.gov.tn demandée à la main (réglages ou fiche). */
sealed interface EtatVerification {
    data object Rien : EtatVerification
    data object EnCours : EtatVerification
    data object HorsLigne : EtatVerification
    /** Aucune fiche Dalil ouverte : rien à vérifier. */
    data object AucuneFiche : EtatVerification
    data class Fini(val bilan: BilanDalil) : EtatVerification
}

/**
 * État de l'écran : question, résultats, fiche ouverte, modèle de sens, Dalil. La base, la recherche et le cache sont
 * dans l'[Entrepot], partagé avec les tâches de fond. Rien de lourd sur le fil principal.
 */
class KifeshViewModel(application: Application) : AndroidViewModel(application) {

    private val entrepot = Entrepot.obtenir(application)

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
    private val dossiers = Dossiers(application)

    /** Langue de l'interface, gardée ; la première fois, celle du téléphone. */
    var langue by mutableStateOf(LangueApp.depuis(preferences.getString(CLE_LANGUE, null), application.resources.configuration.locales[0]))
        private set

    /** Démarches essentielles de l'accueil (chargées après l'ouverture de la base). */
    var essentielles by mutableStateOf<List<Essentielle>>(emptyList())
        private set

    /** « Mes dossiers » : fiches dont des pièces sont cochées, la plus récente d'abord. */
    var mesDossiers by mutableStateOf<List<Pair<Apercu, Dossier>>>(emptyList())
        private set

    /** Pièces cochées de la fiche ouverte. */
    var dossierFiche by mutableStateOf<Dossier?>(null)
        private set

    /** Vérification de la fiche affichée sur dalil.gov.tn ; remise à zéro à chaque fiche ouverte. */
    var verificationFiche by mutableStateOf<EtatVerification>(EtatVerification.Rien)
        private set

    /** Ce que les réglages montrent des données, et la vérification lancée depuis eux. */
    var donnees by mutableStateOf<EtatDonnees?>(null)
        private set
    var derniereVerification by mutableStateOf<Long?>(null)
        private set
    var verificationDonnees by mutableStateOf<EtatVerification>(EtatVerification.Rien)
        private set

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

    var dalil by mutableStateOf<EtatDalil>(EtatDalil.Rien)
        private set

    /** La fiche sûre de la question (recherche évidente) : résumée en tête des résultats, « la réponse en bref ». */
    var ficheEnBref by mutableStateOf<Fiche?>(null)
        private set

    /** Le fichier d'EmbeddingGemma est là (téléchargé et vérifié). */
    var modelePresent by mutableStateOf(ModeleSens.fichier(application).isFile)
        private set
    var telechargement by mutableStateOf(EtatTelechargement())
        private set

    /** La personne a répondu « plus tard » : la proposition devient un simple lien. */
    var propositionModeleMasquee by mutableStateOf(preferences.getBoolean(CLE_MODELE_PLUS_TARD, false))
        private set

    private var tache: Job? = null
    private var tacheDalil: Job? = null

    /** Texte de la dernière question cherchée (pour Dalil et pour relancer après un ajout au cache). */
    private var derniere = ""

    init {
        viewModelScope.launch {
            try {
                entrepot.ouvrir()
                chargerAccueil()
                RafraichissementDalil.programmer(application)
                if (modelePresent) entrepot.vectoriserManquants()
            } catch (e: CancellationException) {
                throw e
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
                if (!etat.enCours) {
                    val avant = modelePresent
                    modelePresent = ModeleSens.fichier(application).isFile
                    if (modelePresent && !avant) entrepot.vectoriserManquants()
                }
            }
        }
    }

    fun changerQuestion(texte: String) {
        question = texte
        // Le modèle se charge pendant que la personne écrit (≈ 2 s sur le Redmi Note 8).
        if (entrepot.sensUtilisable && modelePresent && !entrepot.embeddings.estCharge && texte.isNotBlank()) {
            viewModelScope.launch {
                try {
                    entrepot.embeddings.prechauffer()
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

    /** Nouvelle question : le cas choisi et la recherche Dalil de la précédente ne valent plus. */
    fun chercher() {
        ficheEnBref = null
        cas = null
        casProposes = emptyList()
        tacheDalil?.cancel()
        dalil = EtatDalil.Rien
        relancer(nouvelleQuestion = true)
    }

    private fun relancer(nouvelleQuestion: Boolean = false) {
        val r = entrepot.recherche ?: return
        val texte = question.trim()
        if (texte.isEmpty()) return
        derniere = texte
        tache?.cancel()
        tache = viewModelScope.launch {
            val choisi = cas
            val vecteur = vecteurQuestion(texte)
            val (apercus, resultatBrut, aOuvrir) = withContext(Dispatchers.Default) {
                val debut = System.nanoTime()
                val resultat = r.chercher(texte, lieu, cas, vecteur = vecteur)
                val ids = resultat.candidats.map { it.id }
                val parId = entrepot.depot.apercus(ids)
                if (BuildConfig.DEBUG) {
                    val ms = (System.nanoTime() - debut) / 1_000_000
                    Log.d(TAG, "« $texte » ${ms} ms, sens=${vecteur != null}, évident=${resultat.evident} " +
                        resultat.candidats.joinToString { c -> "${c.id}=%.1f".format(c.score) + (c.sens?.let { " (%.2f)".format(it) } ?: "") })
                }
                Triple(ids.mapNotNull(parId::get), resultat, if (resultat.evident) entrepot.depot.fiche(ids.first()) else null)
            }
            lieuAPreciser = resultatBrut.lieuAPreciser
            if (choisi == null) casProposes = resultatBrut.casAPreciser
            resultats = apercus
            if (nouvelleQuestion) deciderDalil(texte, apercus.isEmpty(), resultatBrut.evident)
            // Recherche évidente : la réponse en bref en tête, les fiches proches en dessous (plus d'ouverture directe).
            ficheEnBref = aOuvrir
        }
    }

    /**
     * Recherche manquée (PRD § 6) : en Wi-Fi, Dalil est interrogé tout de suite si rien n'est trouvé, proposé sinon ;
     * sur données mobiles, seulement sur demande ; hors ligne, la question est gardée pour le prochain Wi-Fi.
     */
    private fun deciderDalil(texte: String, aucunResultat: Boolean, evident: Boolean) {
        if (evident || Recherche.requeteDalil(texte) == null) {
            dalil = EtatDalil.Rien
            return
        }
        dalil = when (Reseau.actuel(getApplication())) {
            Reseau.LIBRE -> if (aucunResultat) {
                chercherSurDalil()
                return
            } else {
                EtatDalil.Proposer(donneesMobiles = false)
            }
            Reseau.FACTURE -> EtatDalil.Proposer(donneesMobiles = true)
            Reseau.AUCUN -> if (aucunResultat) {
                garderPourLeWifi()
                return
            } else {
                EtatDalil.ProposerGarder
            }
        }
    }

    /** Interroge Dalil avec la question en cours (bouton, ou automatiquement en Wi-Fi). */
    fun chercherSurDalil() {
        val requete = Recherche.requeteDalil(derniere) ?: return
        tacheDalil?.cancel()
        dalil = EtatDalil.EnCours
        tacheDalil = viewModelScope.launch {
            dalil = try {
                // Les fiches déjà proposées par la recherche locale ne sont pas répétées.
                val locales = resultats?.map { it.id }.orEmpty().toSet()
                val trouvees = entrepot.dalil.chercher(requete).filterNot { it.id in locales }.take(FICHES_DALIL)
                Log.d(TAG, "Dalil « $requete » : ${trouvees.size} fiche(s)")
                if (trouvees.isEmpty()) EtatDalil.Aucun else EtatDalil.Resultats(withContext(Dispatchers.IO) { trouvees.map { it to entrepot.cache.audience(it) } })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Dalil « $requete »", e)
                EtatDalil.Erreur(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Garde la question en cours ; la tâche de fond la cherchera sur Dalil au prochain Wi-Fi. */
    fun garderPourLeWifi() {
        val requete = Recherche.requeteDalil(derniere) ?: return
        val texte = derniere
        dalil = EtatDalil.Gardee
        viewModelScope.launch {
            withContext(Dispatchers.IO) { entrepot.cache.garderQuestion(texte, requete, System.currentTimeMillis() / 1000) }
            RechercheEnAttente.lancer(getApplication())
        }
    }

    /** Ouvre une fiche trouvée sur Dalil : elle entre d'abord dans le cache (elle se retrouvera hors ligne). */
    fun ouvrirDalil(trouvee: FicheDalil) {
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { entrepot.cache.contient(trouvee.id) }) entrepot.enregistrer(listOf(trouvee))
            ouvrir(trouvee.id)
        }
    }

    /** Vecteur de la question si le modèle de sens est là ; sinon (ou en cas d'échec) la recherche se fait par les mots. */
    private suspend fun vecteurQuestion(texte: String): FloatArray? {
        if (!entrepot.sensUtilisable || !modelePresent) return null
        return try {
            entrepot.embeddings.vectoriserQuestion(texte).also { v ->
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
        viewModelScope.launch { withContext(Dispatchers.IO) { entrepot.depot.fiche(id) }?.let { ouvrirFiche(it) } }
    }

    /** Affiche la fiche ; une fiche Dalil ouverte est suivie pour le rafraîchissement (PRD § 6). */
    private suspend fun ouvrirFiche(ouverte: Fiche) {
        dossierFiche = dossiers.lire(ouverte.id)
        if (fiche?.id != ouverte.id) verificationFiche = EtatVerification.Rien
        fiche = ouverte
        if (ouverte.source == "dalil") {
            withContext(Dispatchers.IO) { entrepot.cache.marquerConsultee(ouverte.id, System.currentTimeMillis() / 1000) }
        }
    }

    /** Relit la fiche affichée sur dalil.gov.tn, à la demande (tout réseau : la personne l'a demandé). */
    fun verifierFiche() {
        val affichee = fiche?.takeIf { it.source == "dalil" } ?: return
        verifier({ verificationFiche = it }) {
            val bilan = entrepot.verifierSurDalil(listOf(affichee.id))
            if (bilan.changees > 0 && fiche?.id == affichee.id) {
                withContext(Dispatchers.IO) { entrepot.depot.fiche(affichee.id) }?.let { fiche = it }
            }
            bilan
        }
    }

    /** Relit les données à montrer dans les réglages. */
    fun chargerDonnees() {
        viewModelScope.launch {
            entrepot.ouvrir()
            donnees = withContext(Dispatchers.IO) { entrepot.cache.etat() }
            derniereVerification = entrepot.derniereVerification
        }
    }

    /** Vérifie maintenant toutes les fiches Dalil déjà ouvertes (les plus récentes d'abord). */
    fun verifierDonnees() {
        verifier({ verificationDonnees = it }) {
            val ids = withContext(Dispatchers.IO) { entrepot.cache.aRafraichir(System.currentTimeMillis() / 1000 + 1, 0) }
                .take(VERIFICATIONS_MAX)
            if (ids.isEmpty()) null else entrepot.verifierSurDalil(ids)
        }
    }

    private fun verifier(etat: (EtatVerification) -> Unit, travail: suspend () -> BilanDalil?) {
        if (Reseau.actuel(getApplication()) == Reseau.AUCUN) {
            etat(EtatVerification.HorsLigne)
            return
        }
        etat(EtatVerification.EnCours)
        viewModelScope.launch {
            val bilan = travail()
            etat(if (bilan == null) EtatVerification.AucuneFiche else EtatVerification.Fini(bilan))
            chargerDonnees()
        }
    }

    fun fermerFiche() {
        fiche = null
        dossierFiche = null
    }

    fun changerLangue(choix: LangueApp) {
        langue = choix
        preferences.edit().putString(CLE_LANGUE, choix.code).apply()
    }

    /** Retour à l'accueil : la question et ses résultats sont oubliés. */
    fun effacer() {
        tache?.cancel()
        tacheDalil?.cancel()
        question = ""
        resultats = null
        ficheEnBref = null
        cas = null
        casProposes = emptyList()
        lieuAPreciser = false
        dalil = EtatDalil.Rien
    }

    /** Une situation de l'accueil : une recherche ordinaire avec sa requête. */
    fun chercherSituation(requete: String) {
        changerQuestion(requete)
        chercher()
    }

    /** Coche ou décoche la pièce [index] de la fiche ouverte ([total] : nombre de pièces affichées). */
    fun basculerPiece(index: Int, total: Int) {
        val ouverte = fiche ?: return
        dossierFiche = dossiers.basculer(ouverte.id, index, total, System.currentTimeMillis() / 1000)
        viewModelScope.launch { chargerDossiers() }
    }

    /** Démarches essentielles et dossiers : lus dans la base, hors du fil principal. */
    private suspend fun chargerAccueil() {
        essentielles = withContext(Dispatchers.IO) {
            Raccourcis.essentielles.mapNotNull { id ->
                entrepot.depot.fiche(id)?.let { f ->
                    Essentielle(Apercu(f.id, f.source, f.titreAr, f.titreFr, f.ministereAr, f.audience, f.ministereFr), resume(f.sectionsAr))
                }
            }
        }
        chargerDossiers()
    }

    private suspend fun chargerDossiers() {
        val tous = dossiers.tous()
        val apercus = withContext(Dispatchers.IO) { entrepot.depot.apercus(tous.map { it.id }) }
        mesDossiers = tous.mapNotNull { d -> apercus[d.id]?.let { it to d } }
    }

    private companion object {
        const val TAG = "Kifesh"
        /**
         * Fiches relues au plus par « Vérifier maintenant » : cinq petites requêtes chacune, une par seconde (politesse
         * envers Dalil), soit moins d'une minute ; les autres attendent la tâche quotidienne.
         */
        private const val VERIFICATIONS_MAX = 10
        const val CLE_LIEU = "lieu"
        const val CLE_LANGUE = "langue"
        const val CLE_MODELE_PLUS_TARD = "modele_plus_tard"
        const val FICHES_DALIL = 10
    }
}
