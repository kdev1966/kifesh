package com.kdev66.kifesh.donnees

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.kdev66.kifesh.dalil.ClientDalil
import com.kdev66.kifesh.dalil.ConfigDalil
import com.kdev66.kifesh.dalil.FicheDalil
import com.kdev66.kifesh.llm.EmbeddingService
import com.kdev66.kifesh.llm.ModeleSens
import com.kdev66.kifesh.recherche.Recherche
import com.kdev66.kifesh.recherche.Sens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Ce que l'écran et les tâches de fond partagent : la base ouverte une seule fois, la recherche (reconstruite après
 * chaque écriture dans le cache), le cache des fiches Dalil, le client Dalil et le modèle de sens.
 */
class Entrepot private constructor(private val context: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val embeddings = EmbeddingService({ ModeleSens.fichier(context) }, scope)

    /** Augmente à chaque fiche ajoutée au cache : l'écran relance alors la recherche en cours s'il le faut. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    private val ouverture = Mutex()
    private val ecriture = Mutex()
    private var base: SQLiteDatabase? = null
    private lateinit var lecteur: LecteurAndroid
    lateinit var depot: DepotFiches
        private set
    lateinit var cache: CacheFiches
        private set
    lateinit var dalil: ClientDalil
        private set

    /** La base livrée a des vecteurs du même modèle que celui du téléphone ; leur dimension. */
    var sensUtilisable = false
        private set
    private var dimension = 0

    @Volatile var recherche: Recherche? = null
        private set

    /** Ouvre la base au premier appel (copie, fusion du cache) ; hors du fil principal. */
    suspend fun ouvrir() = ouverture.withLock {
        if (base != null) return@withLock
        withContext(Dispatchers.IO) {
            val ouverte = BaseLivree.ouvrir(context)
            lecteur = LecteurAndroid(ouverte)
            depot = DepotFiches(lecteur)
            cache = CacheFiches(lecteur)
            dalil = ClientDalil(ConfigDalil.depuisBase(lecteur))
            reconstruire()
            base = ouverte
        }
    }

    private fun reconstruire() {
        val sens = Sens(lecteur)
        sensUtilisable = sens.modele == ModeleSens.IDENTIFIANT
        dimension = sens.dimension
        if (!sensUtilisable) Log.w(TAG, "vecteurs de la base : ${sens.modele}, modèle attendu ${ModeleSens.IDENTIFIANT}")
        recherche = Recherche(lecteur, sens = sens.takeIf { sensUtilisable })
    }

    val modelePresent: Boolean get() = ModeleSens.fichier(context).isFile

    /**
     * Met des fiches Dalil en cache (ouvertes, ou trouvées pour une question gardée), avec leur vecteur si le modèle
     * de sens est là, puis reconstruit la recherche : elles se trouvent dès la question suivante.
     */
    suspend fun enregistrer(fiches: List<FicheDalil>) {
        if (fiches.isEmpty()) return
        ouvrir()
        ecriture.withLock {
            val maintenant = System.currentTimeMillis() / 1000
            for (fiche in fiches) {
                val vecteur = vecteur(fiche)
                withContext(Dispatchers.IO) { cache.enregistrer(fiche, maintenant, vecteur, ModeleSens.IDENTIFIANT.takeIf { vecteur != null }) }
            }
            withContext(Dispatchers.IO) { reconstruire() }
        }
        _revision.value++
    }

    /**
     * Relit ces fiches Dalil sur dalil.gov.tn (PRD § 6) : une fiche changée remplace sa copie (avec son vecteur), une
     * fiche identique garde la sienne et sa date de collecte avance. S'arrête à la première erreur de réseau.
     */
    suspend fun verifierSurDalil(ids: List<String>): BilanDalil {
        ouvrir()
        var verifiees = 0
        val changees = mutableListOf<FicheDalil>()
        val identiques = mutableListOf<String>()
        var injoignable = false
        for (id in ids) {
            val ancienne = withContext(Dispatchers.IO) { cache.ficheDalil(id) } ?: continue
            val nouvelle = try {
                dalil.rafraichir(ancienne)
            } catch (e: IOException) {
                Log.i(TAG, "Dalil injoignable : ${e.message}")
                injoignable = true
                break
            } catch (e: IllegalStateException) {
                Log.w(TAG, "$id : réponse inattendue de Dalil (${e.message}), copie gardée")
                continue
            }
            verifiees++
            if (nouvelle == ancienne) identiques += id else changees += nouvelle
        }
        val maintenant = System.currentTimeMillis() / 1000
        if (identiques.isNotEmpty()) ecriture.withLock { withContext(Dispatchers.IO) { cache.marquerVerifiees(identiques, maintenant) } }
        enregistrer(changees)
        if (verifiees > 0) {
            preferences.edit().putLong(CLE_DERNIERE_VERIFICATION, maintenant).apply()
            _revision.value++
        }
        return BilanDalil(verifiees, changees.size, injoignable)
    }

    /** Dernière vérification sur dalil.gov.tn réussie (secondes), à la main ou en tâche de fond. */
    val derniereVerification: Long?
        get() = preferences.getLong(CLE_DERNIERE_VERIFICATION, 0L).takeIf { it > 0 }

    private val preferences by lazy { context.getSharedPreferences("dalil", Context.MODE_PRIVATE) }

    /** Le modèle de sens vient d'arriver : les fiches déjà en cache reçoivent leur vecteur. */
    suspend fun vectoriserManquants() {
        ouvrir()
        if (!sensUtilisable || !modelePresent) return
        ecriture.withLock {
            val ids = withContext(Dispatchers.IO) { cache.sansVecteur() }
            if (ids.isEmpty()) return@withLock
            for (id in ids) {
                val fiche = withContext(Dispatchers.IO) { cache.ficheDalil(id) } ?: continue
                val vecteur = vecteur(fiche) ?: continue
                withContext(Dispatchers.IO) { cache.enregistrerVecteur(id, vecteur, ModeleSens.IDENTIFIANT) }
            }
            withContext(Dispatchers.IO) { reconstruire() }
            Log.i(TAG, "${ids.size} fiche(s) en cache vectorisée(s)")
        }
        _revision.value++
    }

    /** Vecteur d'une fiche, comme le seeder (titre arabe | ministère, premières pièces), coupé à la dimension de la base. */
    private suspend fun vecteur(fiche: FicheDalil): FloatArray? {
        if (!sensUtilisable || !modelePresent) return null
        val texte = listOf(fiche.ministereAr, *fiche.sections.documents.take(PIECES).toTypedArray())
            .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ; ")
        return try {
            Sens.couper(embeddings.vectoriserFiche(fiche.titreAr, texte).valeurs, dimension)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "vecteur de ${fiche.id}", e)
            null
        }
    }

    companion object {
        private const val TAG = "KifeshEntrepot"
        private const val PIECES = 5 // comme vecteurs.DOCUMENTS_MAX du seeder
        private const val CLE_DERNIERE_VERIFICATION = "derniere_verification"

        @Volatile private var instance: Entrepot? = null

        fun obtenir(context: Context): Entrepot =
            instance ?: synchronized(this) { instance ?: Entrepot(context.applicationContext).also { instance = it } }
    }
}

/** Résultat d'une vérification sur dalil.gov.tn : fiches relues, fiches changées, et si Dalil a cessé de répondre. */
data class BilanDalil(val verifiees: Int, val changees: Int, val injoignable: Boolean)
