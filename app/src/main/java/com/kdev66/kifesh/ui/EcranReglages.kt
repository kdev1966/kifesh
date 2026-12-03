package com.kdev66.kifesh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.BuildConfig
import com.kdev66.kifesh.R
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
) {
    val ouvrir = ouvreurDeLien()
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
