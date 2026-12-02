package com.kdev66.kifesh.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.CircularProgressIndicator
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

@Composable
fun EcranRecherche(
    chargement: Boolean,
    erreur: String?,
    question: String,
    resultats: List<Apercu>?,
    telephoneEnFrancais: Boolean,
    changerQuestion: (String) -> Unit,
    chercher: () -> Unit,
    ouvrir: (String) -> Unit,
) {
    val clavier = LocalSoftwareKeyboardController.current
    val lancer = {
        clavier?.hide()
        chercher()
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.recherche_titre), style = MaterialTheme.typography.headlineMedium)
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
        when {
            chargement -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text(stringResource(R.string.chargement), modifier = Modifier.padding(top = 8.dp))
            }
            erreur != null -> Text(stringResource(R.string.erreur_base, erreur), color = MaterialTheme.colorScheme.error)
            resultats == null -> Unit
            resultats.isEmpty() -> Text(stringResource(R.string.aucun_resultat))
            else -> {
                Text(stringResource(R.string.propositions), style = MaterialTheme.typography.titleSmall)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(resultats, key = { it.id }) { apercu ->
                        CarteResultat(apercu, telephoneEnFrancais) { ouvrir(apercu.id) }
                    }
                }
            }
        }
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
