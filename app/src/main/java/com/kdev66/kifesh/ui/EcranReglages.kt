package com.kdev66.kifesh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.BuildConfig
import com.kdev66.kifesh.EtatVerification
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.EtatDonnees
import com.kdev66.kifesh.recherche.Lieu

private const val URL_CONFIDENTIALITE = "https://github.com/kdev1966/kifesh/blob/main/publication/confidentialite.md"

/** Réglages : langue, modèle de sens, lieu par défaut, confidentialité, version. */
@Composable
fun EcranReglages(
    langue: LangueApp,
    changerLangue: (LangueApp) -> Unit,
    lieu: Lieu?,
    choisirLieu: (Lieu?) -> Unit,
    modele: ModeleProposition,
    donnees: DonneesReglages? = null,
) {
    val ouvrir = ouvreurDeLien()
    if (donnees != null) LaunchedEffect(Unit) { donnees.charger() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.onglet_reglages), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Couleurs.sarcelle) }
        item {
            CarteBlanche(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reglages_langue), fontWeight = FontWeight.SemiBold)
                SelecteurLangue(langue, changerLangue)
            }
        }
        item {
            CarteBlanche(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reglages_lieu), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.reglages_lieu_texte), fontSize = 13.sp, color = Couleurs.texteDoux)
                val options = listOf(null, Lieu.TUNISIE, Lieu.ETRANGER)
                Bascule(
                    listOf(stringResource(R.string.lieu_demander), stringResource(R.string.lieu_tunisie), stringResource(R.string.lieu_etranger)),
                    options.indexOf(lieu),
                    { choisirLieu(options[it]) },
                )
            }
        }
        item { CarteModele(modele, plusTard = false, modifier = Modifier.fillMaxWidth()) }
        if (donnees != null) item { CarteDonnees(donnees) }
        item {
            CarteBlanche(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reglages_apropos), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.reglages_apropos_texte), fontSize = 13.sp, color = Couleurs.texteDoux)
                Text(stringResource(R.string.reglages_version, BuildConfig.VERSION_NAME), fontSize = 13.sp, color = Couleurs.texteDoux)
                TextButton(onClick = { ouvrir(URL_CONFIDENTIALITE) }) { Text(stringResource(R.string.reglages_confidentialite)) }
            }
        }
    }
}

/** Ce que la carte « Données » montre et peut faire. */
class DonneesReglages(
    val etat: EtatDonnees?,
    val derniereVerification: Long?,
    val verification: EtatVerification,
    val charger: () -> Unit,
    val verifier: () -> Unit,
)

/**
 * D'où viennent les fiches et comment elles se tiennent à jour (PRD § 6) : la base livrée avec l'app, les fiches
 * Dalil ouvertes relues chaque jour en Wi-Fi, et une vérification à la demande.
 */
@Composable
private fun CarteDonnees(donnees: DonneesReglages) {
    CarteBlanche(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.donnees_titre), fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.donnees_texte), fontSize = 13.sp, color = Couleurs.texteDoux)
        donnees.etat?.let { e ->
            val base = e.dateBase?.let { stringResource(R.string.donnees_base_datee, date(it), e.fiches) }
                ?: stringResource(R.string.donnees_base, e.fiches)
            Text(base, fontSize = 13.sp)
            Text(stringResource(R.string.donnees_suivies, e.suivies, e.venuesDeDalil), fontSize = 13.sp)
        }
        Text(
            donnees.derniereVerification?.let { stringResource(R.string.donnees_derniere, date(it)) }
                ?: stringResource(R.string.donnees_jamais),
            fontSize = 13.sp,
        )
        if (donnees.verification == EtatVerification.EnCours) {
            MessageVerification(donnees.verification)
        } else {
            OutlinedButton(onClick = donnees.verifier) { Text(stringResource(R.string.donnees_verifier)) }
            MessageVerification(donnees.verification)
        }
    }
}

/** Ce que la vérification sur dalil.gov.tn a donné ; rien tant qu'elle n'a pas été demandée. [fiche] : une seule. */
@Composable
fun MessageVerification(etat: EtatVerification, fiche: Boolean = false) {
    val texte = when (etat) {
        EtatVerification.Rien -> return
        EtatVerification.EnCours -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.verif_en_cours), fontSize = 13.sp, color = Couleurs.texteDoux)
            }
            return
        }
        EtatVerification.HorsLigne -> stringResource(R.string.verif_hors_ligne)
        EtatVerification.AucuneFiche -> stringResource(R.string.verif_aucune)
        is EtatVerification.Fini -> when {
            etat.bilan.injoignable && etat.bilan.verifiees == 0 -> stringResource(R.string.verif_injoignable)
            fiche -> stringResource(if (etat.bilan.changees > 0) R.string.fiche_mise_a_jour else R.string.fiche_a_jour)
            else -> stringResource(R.string.verif_bilan, etat.bilan.verifiees, etat.bilan.changees) +
                if (etat.bilan.injoignable) " " + stringResource(R.string.verif_interrompue) else ""
        }
    }
    Text(texte, fontSize = 13.sp, color = Couleurs.sarcelle, fontWeight = FontWeight.Medium)
}
