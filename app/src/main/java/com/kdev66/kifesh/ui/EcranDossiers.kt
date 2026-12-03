package com.kdev66.kifesh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.Dossier

/** « Mes dossiers » : les fiches dont des pièces sont cochées, la plus récemment touchée d'abord. */
@Composable
fun EcranDossiers(dossiers: List<Pair<Apercu, Dossier>>, langue: LangueApp, ouvrir: (String) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.onglet_dossiers), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Couleurs.sarcelle)
        }
        if (dossiers.isEmpty()) {
            item {
                CarteBlanche(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(painterResource(R.drawable.ic_dossier), contentDescription = null, tint = Couleurs.sarcelle, modifier = Modifier.size(40.dp))
                        Text(stringResource(R.string.dossiers_vide), textAlign = TextAlign.Center, color = Couleurs.texteDoux)
                    }
                }
            }
        } else {
            items(dossiers, key = { it.first.id }) { (apercu, dossier) ->
                CarteDossier(apercu, dossier, langue, { ouvrir(apercu.id) }, Modifier.fillMaxWidth())
            }
        }
    }
}
