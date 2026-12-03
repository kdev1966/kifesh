package com.kdev66.kifesh.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kdev66.kifesh.EtatDalil
import com.kdev66.kifesh.R
import com.kdev66.kifesh.dalil.FicheDalil
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.llm.EtatTelechargement
import com.kdev66.kifesh.llm.ModeleSens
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
    modele: ModeleProposition,
    dalil: EtatDalil,
    changerQuestion: (String) -> Unit,
    choisirLieu: (Lieu?) -> Unit,
    choisirCas: (Cas?) -> Unit,
    chercher: () -> Unit,
    ouvrir: (String) -> Unit,
    chercherDalil: () -> Unit,
    garderDalil: () -> Unit,
    ouvrirDalil: (FicheDalil) -> Unit,
) {
    val clavier = LocalSoftwareKeyboardController.current
    val lancer = {
        clavier?.hide()
        chercher()
    }
    // La dictée écrit dans le champ et, au texte définitif, lance la recherche ; la question reste modifiable.
    val dictee = rememberDictee { texte, definitif ->
        changerQuestion(texte)
        if (definitif) lancer()
    }
    val contexte = LocalContext.current
    val permissionMicro = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accordee ->
        if (accordee) dictee.demarrer() else dictee.signalerMicroRefuse()
    }
    val dicter = {
        clavier?.hide()
        if (contexte.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            dictee.demarrer()
        } else {
            permissionMicro.launch(Manifest.permission.RECORD_AUDIO)
        }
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
                    Row {
                        if (dictee.disponible) {
                            IconButton(onClick = dicter, enabled = !chargement && erreur == null && !dictee.ecoute) {
                                Icon(painterResource(R.drawable.ic_micro), contentDescription = stringResource(R.string.voix_bouton))
                            }
                        }
                        IconButton(onClick = lancer, enabled = question.isNotBlank()) {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.recherche_bouton))
                        }
                    }
                },
            )
        }
        if (dictee.ecoute || dictee.erreur != null) item { CarteDictee(dictee) }
        if (modele.carteVisible) item { CarteModele(modele) }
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
                partieDalil(dalil, telephoneEnFrancais, chercherDalil, garderDalil, ouvrirDalil)
            }
        }
        if (modele.lienVisible) {
            item {
                TextButton(onClick = { modele.telecharger(false) }) {
                    Text(stringResource(R.string.modele_lien, (ModeleSens.TAILLE / 1_000_000).toInt()))
                }
            }
        }
    }
}

/** Le modèle de sens et ce que la personne peut en faire (PRD § 10, téléchargement des modèles). */
class ModeleProposition(
    val present: Boolean,
    val etat: EtatTelechargement,
    val masquee: Boolean,
    val telecharger: (donneesMobiles: Boolean) -> Unit,
    val annuler: () -> Unit,
    val masquer: () -> Unit,
) {
    /** Proposé tant que le modèle manque, sauf après « plus tard » ; toujours visible pendant le téléchargement. */
    val carteVisible get() = !present && (etat.enCours || !masquee)
    val lienVisible get() = !present && !etat.enCours && masquee
}

@Composable
private fun CarteModele(modele: ModeleProposition) {
    val contexte = LocalContext.current
    // Gardé à travers la demande de permission (l'écran peut se recomposer pendant le dialogue).
    val donneesMobiles = remember { booleanArrayOf(false) }
    // Android 13+ : la notification de progression demande une permission ; le téléchargement part quelle que soit
    // la réponse.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        modele.telecharger(donneesMobiles[0])
    }
    val lancer = { mobiles: Boolean ->
        donneesMobiles[0] = mobiles
        val aDemander = Build.VERSION.SDK_INT >= 33 && contexte.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (aDemander) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else modele.telecharger(mobiles)
    }
    val totalMo = (ModeleSens.TAILLE / 1_000_000).toInt()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.modele_titre), style = MaterialTheme.typography.titleSmall)
            val etat = modele.etat
            if (etat.enCours) {
                if (etat.enAttente) {
                    Text(stringResource(R.string.modele_attente))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.modele_progression, (etat.recu / 1_000_000).toInt(), totalMo))
                    LinearProgressIndicator(progress = { etat.recu.toFloat() / etat.total }, modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (etat.enAttente) OutlinedButton(onClick = { lancer(true) }) { Text(stringResource(R.string.modele_donnees)) }
                    TextButton(onClick = modele.annuler) { Text(stringResource(R.string.modele_annuler)) }
                }
            } else {
                Text(stringResource(R.string.modele_texte, totalMo), style = MaterialTheme.typography.bodyMedium)
                etat.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { lancer(false) }) { Text(stringResource(R.string.modele_wifi)) }
                    OutlinedButton(onClick = { lancer(true) }) { Text(stringResource(R.string.modele_donnees)) }
                    TextButton(onClick = modele.masquer) { Text(stringResource(R.string.modele_plus_tard)) }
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

/** Dalil après une recherche locale (PRD § 6) : bouton, attente, résultats, ou question gardée hors ligne. */
private fun androidx.compose.foundation.lazy.LazyListScope.partieDalil(
    etat: EtatDalil,
    telephoneEnFrancais: Boolean,
    chercher: () -> Unit,
    garder: () -> Unit,
    ouvrir: (FicheDalil) -> Unit,
) {
    when (etat) {
        EtatDalil.Rien -> Unit
        is EtatDalil.Proposer -> item {
            OutlinedButton(onClick = chercher, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (etat.donneesMobiles) R.string.dalil_chercher_mobile else R.string.dalil_chercher))
            }
        }
        EtatDalil.ProposerGarder -> item {
            OutlinedButton(onClick = garder, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.dalil_garder)) }
        }
        EtatDalil.EnCours -> item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.dalil_en_cours))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        EtatDalil.Aucun -> item { Text(stringResource(R.string.dalil_aucun)) }
        is EtatDalil.Erreur -> item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.dalil_erreur, etat.message), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = chercher) { Text(stringResource(R.string.dalil_reessayer)) }
            }
        }
        EtatDalil.Gardee -> item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Text(stringResource(R.string.dalil_gardee), modifier = Modifier.padding(12.dp))
            }
        }
        is EtatDalil.Resultats -> {
            item { Text(stringResource(R.string.dalil_titre), style = MaterialTheme.typography.titleSmall) }
            items(etat.fiches, key = { "dalil-" + it.first.id }) { (trouvee, audience) ->
                val apercu = Apercu(trouvee.id, "dalil", trouvee.titreAr, null, trouvee.ministereAr.ifEmpty { null }, audience)
                CarteResultat(apercu, telephoneEnFrancais) { ouvrir(trouvee) }
            }
        }
    }
}

/** Pendant la dictée : langue, fin ou annulation, et d'où passe la voix ; après un échec, pourquoi. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarteDictee(dictee: Dictee) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val code = dictee.erreur
            if (dictee.ecoute) {
                Text(stringResource(R.string.voix_ecoute), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (code != null) {
                Text(
                    when (code) {
                        android.speech.SpeechRecognizer.ERROR_NO_MATCH, android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            stringResource(R.string.voix_rien)
                        android.speech.SpeechRecognizer.ERROR_NETWORK, android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            stringResource(R.string.voix_reseau)
                        android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stringResource(R.string.voix_micro_refuse)
                        else -> stringResource(R.string.voix_erreur, code)
                    },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(LangueDictee.ARABE to R.string.voix_arabe, LangueDictee.FRANCAIS to R.string.voix_francais).forEach { (l, texte) ->
                    // Couleur principale pour la langue choisie : celle par défaut se confond avec le fond de la carte.
                    FilterChip(
                        selected = dictee.langue == l,
                        onClick = { dictee.demarrer(l) },
                        label = { Text(stringResource(texte)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dictee.ecoute) {
                    Button(onClick = dictee::finir) { Text(stringResource(R.string.voix_arreter)) }
                    TextButton(onClick = dictee::arreter) { Text(stringResource(R.string.voix_annuler)) }
                } else {
                    TextButton(onClick = dictee::effacerErreur) { Text(stringResource(R.string.voix_annuler)) }
                }
            }
            Text(
                stringResource(R.string.voix_vie_privee),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
