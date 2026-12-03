package com.kdev66.kifesh.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.recherche.Cas
import com.kdev66.kifesh.recherche.Lieu

@Composable
fun EcranRecherche(
    chargement: Boolean,
    erreur: String?,
    question: String,
    resultats: List<Apercu>?,
    lieu: Lieu?,
    lieuAPreciser: Boolean,
    cas: Cas?,
    casProposes: List<Cas>,
    telephoneEnFrancais: Boolean,
    changerQuestion: (String) -> Unit,
    choisirLieu: (Lieu?) -> Unit,
    choisirCas: (Cas?) -> Unit,
    chercher: () -> Unit,
    ouvrir: (String) -> Unit,
) {
    val clavier = LocalSoftwareKeyboardController.current
    val lancer = {
        clavier?.hide()
        chercher()
    }
    // Un seul défilement pour tout l'écran : titre, champ, questions de clarification et résultats.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.recherche_titre), style = MaterialTheme.typography.headlineMedium) }
        item {
            OutlinedTextField(
                value = question,
                onValueChange = changerQuestion,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.recherche_indice)) },
                singleLine = true,
                enabled = !chargement && erreur == null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { lancer() }),
                trailingIcon = {
                    IconButton(onClick = lancer, enabled = question.isNotBlank()) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.recherche_bouton))
                    }
                },
            )
        }
        when {
            chargement -> item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.chargement), modifier = Modifier.padding(top = 8.dp))
                }
            }
            erreur != null -> item {
                Text(stringResource(R.string.erreur_base, erreur), color = MaterialTheme.colorScheme.error)
            }
            resultats == null -> Unit
            else -> {
                // Si le lieu choisi a tout écarté, les boutons restent là pour l'effacer.
                item { ChoixDuLieu(lieu, lieuAPreciser, telephoneEnFrancais, choisirLieu) }
                item { ChoixDuCas(cas, casProposes, telephoneEnFrancais, choisirCas) }
                if (resultats.isEmpty()) {
                    item { Text(stringResource(R.string.aucun_resultat)) }
                } else {
                    item { Text(stringResource(R.string.propositions), style = MaterialTheme.typography.titleSmall) }
                    items(resultats, key = { it.id }) { apercu ->
                        CarteResultat(apercu, telephoneEnFrancais) { ouvrir(apercu.id) }
                    }
                }
            }
        }
    }
}

/**
 * Clarification « en Tunisie / à l'étranger » (PRD § 5.2). Mise en avant quand les candidates mêlent les deux publics
 * et que le lieu n'est pas connu ; sinon, deux boutons discrets pour changer le lieu choisi ou l'effacer.
 */
@Composable
private fun ChoixDuLieu(lieu: Lieu?, aPreciser: Boolean, telephoneEnFrancais: Boolean, choisir: (Lieu?) -> Unit) {
    val libelles = if (telephoneEnFrancais) Libelles.FR else Libelles.AR
    val boutons = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Lieu.TUNISIE to libelles.audienceTunisie, Lieu.ETRANGER to libelles.audienceEtranger)
                .forEach { (choix, texte) ->
                    FilterChip(
                        selected = lieu == choix,
                        // Toucher le lieu déjà choisi l'efface : toutes les fiches reviennent.
                        onClick = { choisir(if (lieu == choix) null else choix) },
                        label = { Text(texte) },
                    )
                }
        }
    }
    if (aPreciser) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.lieu_question), style = MaterialTheme.typography.titleSmall)
                boutons()
            }
        }
    } else if (lieu != null) {
        boutons()
    }
}

/**
 * Clarification « première fois / renouvellement / perte » (PRD § 5.2), proposée seulement quand les fiches proches
 * couvrent des cas différents. Toucher le cas choisi l'efface.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoixDuCas(cas: Cas?, proposes: List<Cas>, telephoneEnFrancais: Boolean, choisir: (Cas?) -> Unit) {
    if (proposes.isEmpty()) return
    val libelles = if (telephoneEnFrancais) Libelles.FR else Libelles.AR
    val boutons = @Composable {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            proposes.forEach { choix ->
                FilterChip(
                    selected = cas == choix,
                    onClick = { choisir(if (cas == choix) null else choix) },
                    label = { Text(libelles.cas(choix)) },
                )
            }
        }
    }
    if (cas == null) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cas_question), style = MaterialTheme.typography.titleSmall)
                boutons()
            }
        }
    } else {
        boutons()
    }
}

@Composable
private fun CarteResultat(apercu: Apercu, telephoneEnFrancais: Boolean, ouvrir: () -> Unit) {
    val libelles = if (telephoneEnFrancais) Libelles.FR else Libelles.AR
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = ouvrir)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (telephoneEnFrancais) apercu.titreFr ?: apercu.titreAr else apercu.titreAr,
                style = MaterialTheme.typography.titleMedium,
            )
            val details = listOfNotNull(apercu.ministereAr, libelles.audience(apercu.audience))
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
