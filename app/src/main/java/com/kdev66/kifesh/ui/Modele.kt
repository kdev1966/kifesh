package com.kdev66.kifesh.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kdev66.kifesh.R
import com.kdev66.kifesh.llm.EtatTelechargement
import com.kdev66.kifesh.llm.ModeleSens

/** Le modèle de sens et ce que la personne peut en faire (PRD § 10, téléchargement des modèles). */
class ModeleProposition(
    val present: Boolean,
    val etat: EtatTelechargement,
    val masquee: Boolean,
    val telecharger: (donneesMobiles: Boolean) -> Unit,
    val annuler: () -> Unit,
    val masquer: () -> Unit,
) {
    /** Proposé à l'accueil tant que le modèle manque, sauf après « plus tard » ; toujours visible pendant le téléchargement. */
    val carteVisible get() = !present && (etat.enCours || !masquee)
}

/**
 * Proposition, progression ou annulation du téléchargement d'EmbeddingGemma. [plusTard] : le bouton « Plus tard »
 * (à l'accueil ; pas dans les réglages).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarteModele(modele: ModeleProposition, plusTard: Boolean = true, modifier: Modifier = Modifier) {
    val contexte = LocalContext.current
    // Gardé à travers la demande de permission (l'écran peut se recomposer pendant le dialogue).
    val donneesMobiles = remember { booleanArrayOf(false) }
    // Android 13+ : la notification de progression demande une permission ; le téléchargement part quelle que soit la réponse.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        modele.telecharger(donneesMobiles[0])
    }
    val lancer = { mobiles: Boolean ->
        donneesMobiles[0] = mobiles
        val aDemander = Build.VERSION.SDK_INT >= 33 &&
            contexte.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (aDemander) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else modele.telecharger(mobiles)
    }
    val totalMo = (ModeleSens.TAILLE / 1_000_000).toInt()
    CarteBlanche(modifier) {
        Text(stringResource(R.string.modele_titre), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        val etat = modele.etat
        when {
            modele.present -> Text(stringResource(R.string.modele_present), style = MaterialTheme.typography.bodyMedium)
            etat.enCours -> {
                if (etat.enAttente) {
                    Text(stringResource(R.string.modele_attente))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.modele_progression, (etat.recu / 1_000_000).toInt(), totalMo))
                    LinearProgressIndicator(progress = { etat.recu.toFloat() / etat.total }, modifier = Modifier.fillMaxWidth())
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (etat.enAttente) OutlinedButton(onClick = { lancer(true) }) { Text(stringResource(R.string.modele_donnees)) }
                    TextButton(onClick = modele.annuler) { Text(stringResource(R.string.modele_annuler)) }
                }
            }
            else -> {
                Text(stringResource(R.string.modele_texte, totalMo), style = MaterialTheme.typography.bodyMedium)
                etat.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { lancer(false) }) { Text(stringResource(R.string.modele_wifi)) }
                    OutlinedButton(onClick = { lancer(true) }) { Text(stringResource(R.string.modele_donnees)) }
                    if (plusTard) TextButton(onClick = modele.masquer) { Text(stringResource(R.string.modele_plus_tard)) }
                }
            }
        }
    }
}
