package com.kdev66.kifesh.ui

import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.EtatDalil
import com.kdev66.kifesh.Essentielle
import com.kdev66.kifesh.R
import com.kdev66.kifesh.dalil.FicheDalil
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.Dossier
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.recherche.Cas
import com.kdev66.kifesh.recherche.Lieu

/** Tout ce que l'onglet Accueil montre et peut faire. */
class EtatRecherche(
    val chargement: Boolean,
    val erreur: String?,
    val question: String,
    val resultats: List<Apercu>?,
    val lieu: Lieu?,
    val lieuAPreciser: Boolean,
    val cas: Cas?,
    val casProposes: List<Cas>,
    val dalil: EtatDalil,
    val essentielles: List<Essentielle>,
    val dernierDossier: Pair<Apercu, Dossier>?,
    /** Recherche évidente : la fiche résumée en tête des résultats. */
    val ficheEnBref: Fiche? = null,
)

class ActionsRecherche(
    val changerQuestion: (String) -> Unit,
    val chercher: () -> Unit,
    val effacer: () -> Unit,
    val chercherSituation: (String) -> Unit,
    val choisirLieu: (Lieu?) -> Unit,
    val choisirCas: (Cas?) -> Unit,
    val ouvrir: (String) -> Unit,
    val chercherDalil: () -> Unit,
    val garderDalil: () -> Unit,
    val ouvrirDalil: (FicheDalil) -> Unit,
    val changerLangue: (LangueApp) -> Unit,
)

/**
 * Accueil (direction A « Chaux et bleu », grand micro sous l'arche) tant qu'aucune question n'est cherchée ; ensuite la question en haut,
 * les clarifications, les fiches proches et Dalil. Le retour arrière ramène à l'accueil.
 */
@Composable
fun EcranRecherche(etat: EtatRecherche, actions: ActionsRecherche, langue: LangueApp, modele: ModeleProposition) {
    val clavier = LocalSoftwareKeyboardController.current
    val lancer = {
        clavier?.hide()
        actions.chercher()
    }
    // La dictée écrit dans le champ et, au texte définitif, lance la recherche ; la question reste modifiable.
    val dictee = rememberDictee(langue) { texte, definitif ->
        actions.changerQuestion(texte)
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
    val pret = !etat.chargement && etat.erreur == null
    val resultats = etat.resultats
    BackHandler(enabled = resultats != null || etat.question.isNotEmpty()) {
        dictee.arreter()
        actions.effacer()
    }

    // Accueil ⇄ résultats : repartir du haut, où sont la question et les clarifications.
    val liste = rememberLazyListState()
    LaunchedEffect(resultats == null) { liste.scrollToItem(0) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = liste,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (resultats == null) {
            item { EnTeteAccueil(langue, actions.changerLangue) }
            item {
                CarteMicro(dictee, dicter, actif = pret) {
                    ChampQuestion(etat.question, actions.changerQuestion, lancer, pret, surFonce = true)
                }
            }
            item { EtatBase(etat) }
            if (pret) {
                item { CarrouselSituations(langue) { actions.chercherSituation(it.requete) } }
                item { CarrouselEssentielles(etat.essentielles, langue, actions.ouvrir) }
                etat.dernierDossier?.let { (apercu, dossier) ->
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TitreDeSection(stringResource(R.string.dossier_titre), Modifier.padding(horizontal = 16.dp))
                            CarteDossier(apercu, dossier, langue, { actions.ouvrir(apercu.id) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                        }
                    }
                }
                if (modele.carteVisible) item { CarteModele(modele, modifier = Modifier.padding(horizontal = 16.dp)) }
                item { PiedAccueil() }
            }
        } else {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { dictee.arreter(); actions.effacer() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.retour_accueil))
                    }
                    Box(Modifier.weight(1f)) {
                        ChampQuestion(etat.question, actions.changerQuestion, lancer, pret, surFonce = false, effacer = actions.effacer)
                    }
                    if (dictee.disponible) {
                        IconButton(onClick = dicter, enabled = pret && !dictee.ecoute) {
                            Icon(painterResource(R.drawable.ic_micro), contentDescription = stringResource(R.string.voix_bouton), tint = Couleurs.primaire)
                        }
                    }
                }
            }
            if (dictee.ecoute || dictee.erreur != null) {
                item {
                    CarteBlanche(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        if (dictee.ecoute) {
                            Text(stringResource(R.string.voix_ecoute), style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        EtatDictee(dictee, surFonce = false)
                    }
                }
            }
            item { ChoixDuLieu(etat.lieu, etat.lieuAPreciser, langue, actions.choisirLieu) }
            item { ChoixDuCas(etat.cas, etat.casProposes, langue, actions.choisirCas) }
            if (resultats.isEmpty()) {
                item { Text(stringResource(R.string.aucun_resultat), modifier = Modifier.padding(horizontal = 16.dp)) }
            } else {
                val enBref = etat.ficheEnBref
                val apercuEnBref = enBref?.let { f -> resultats.firstOrNull { it.id == f.id } }
                if (enBref != null && apercuEnBref != null) {
                    item(key = "en-bref") { CarteEnBref(enBref, apercuEnBref, langue) { actions.ouvrir(enBref.id) } }
                    val autres = resultats.filter { it.id != enBref.id }
                    if (autres.isNotEmpty()) {
                        item { TitreDeSection(stringResource(R.string.autres_demarches), Modifier.padding(horizontal = 16.dp)) }
                        items(autres, key = { it.id }) { apercu -> CarteResultat(apercu, langue) { actions.ouvrir(apercu.id) } }
                    }
                } else {
                    item { TitreDeSection(stringResource(R.string.propositions), Modifier.padding(horizontal = 16.dp)) }
                    items(resultats, key = { it.id }) { apercu -> CarteResultat(apercu, langue) { actions.ouvrir(apercu.id) } }
                }
            }
            partieDalil(etat.dalil, langue, actions.chercherDalil, actions.garderDalil, actions.ouvrirDalil)
        }
    }
}

@Composable
private fun EtatBase(etat: EtatRecherche) {
    when {
        etat.chargement -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text(stringResource(R.string.chargement), modifier = Modifier.padding(top = 8.dp))
        }
        etat.erreur != null -> Text(
            stringResource(R.string.erreur_base, etat.erreur),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/** Le champ de la question : blanc sur l'arche bleue de l'accueil, encadré sur l'écran des résultats. */
@Composable
private fun ChampQuestion(
    question: String,
    changer: (String) -> Unit,
    lancer: () -> Unit,
    actif: Boolean,
    surFonce: Boolean,
    effacer: (() -> Unit)? = null,
) {
    val couleurs = if (surFonce) {
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            disabledContainerColor = Color.White,
            focusedBorderColor = Couleurs.accent,
            unfocusedBorderColor = Color.Transparent,
        )
    } else {
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            unfocusedBorderColor = Couleurs.trait,
        )
    }
    OutlinedTextField(
        value = question,
        onValueChange = changer,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(if (surFonce) R.string.accueil_ecrire else R.string.recherche_indice)) },
        singleLine = true,
        enabled = actif,
        shape = RoundedCornerShape(16.dp),
        colors = couleurs,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { lancer() }),
        trailingIcon = {
            Row {
                if (effacer != null && question.isNotEmpty()) {
                    IconButton(onClick = effacer) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.effacer)) }
                }
                IconButton(onClick = lancer, enabled = actif && question.isNotBlank()) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.recherche_bouton), tint = Couleurs.primaire)
                }
            }
        },
    )
}

/**
 * Fin ou annulation pendant l'écoute, raison d'un échec, et d'où passe la voix ; la dictée se fait dans la langue
 * de l'interface. [surFonce] : dans l'arche bleue de l'accueil.
 */
@Composable
fun EtatDictee(dictee: Dictee, surFonce: Boolean) {
    val texte = if (surFonce) Color.White else Couleurs.texte
    val doux = if (surFonce) Color.White.copy(alpha = 0.8f) else Couleurs.texteDoux
    Column(horizontalAlignment = if (surFonce) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        dictee.erreur?.let { code ->
            Text(
                when (code) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> stringResource(R.string.voix_rien)
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> stringResource(R.string.voix_reseau)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stringResource(R.string.voix_micro_refuse)
                    else -> stringResource(R.string.voix_erreur, code)
                },
                color = if (surFonce) Couleurs.accent else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (dictee.ecoute || dictee.erreur != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dictee.ecoute) {
                    Button(onClick = dictee::finir) { Text(stringResource(R.string.voix_arreter)) }
                    TextButton(onClick = dictee::arreter) { Text(stringResource(R.string.voix_annuler), color = texte) }
                } else {
                    TextButton(onClick = dictee::effacerErreur) { Text(stringResource(R.string.voix_annuler), color = texte) }
                }
            }
            Text(stringResource(R.string.voix_vie_privee), fontSize = 12.sp, color = doux)
        }
    }
}

/**
 * Clarification « en Tunisie / à l'étranger » (PRD § 5.2). Mise en avant quand les candidates mêlent les deux publics
 * et que le lieu n'est pas connu ; sinon, deux pastilles discrètes pour changer le lieu choisi ou l'effacer.
 */
@Composable
private fun ChoixDuLieu(lieu: Lieu?, aPreciser: Boolean, langue: LangueApp, choisir: (Lieu?) -> Unit) {
    val libelles = if (langue == LangueApp.FR) Libelles.FR else Libelles.AR
    val boutons = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Lieu.TUNISIE to libelles.audienceTunisie, Lieu.ETRANGER to libelles.audienceEtranger).forEach { (choix, texte) ->
                // Toucher le lieu déjà choisi l'efface : toutes les fiches reviennent.
                FilterChip(selected = lieu == choix, onClick = { choisir(if (lieu == choix) null else choix) }, label = { Text(texte) })
            }
        }
    }
    if (aPreciser) {
        CarteQuestion(stringResource(R.string.lieu_question)) { boutons() }
    } else if (lieu != null) {
        Box(Modifier.padding(horizontal = 16.dp)) { boutons() }
    }
}

/** Clarification « première fois / renouvellement / perte », proposée quand les fiches proches couvrent des cas différents. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoixDuCas(cas: Cas?, proposes: List<Cas>, langue: LangueApp, choisir: (Cas?) -> Unit) {
    if (proposes.isEmpty()) return
    val libelles = if (langue == LangueApp.FR) Libelles.FR else Libelles.AR
    val boutons = @Composable {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            proposes.forEach { choix ->
                FilterChip(selected = cas == choix, onClick = { choisir(if (cas == choix) null else choix) }, label = { Text(libelles.cas(choix)) })
            }
        }
    }
    if (cas == null) CarteQuestion(stringResource(R.string.cas_question)) { boutons() } else Box(Modifier.padding(horizontal = 16.dp)) { boutons() }
}

/** Une question de clarification, sur fond terracotta clair : elle se distingue des fiches. */
@Composable
private fun CarteQuestion(question: String, boutons: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .background(Couleurs.accentClair, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(question, fontWeight = FontWeight.SemiBold, color = Couleurs.texte)
        boutons()
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CarteResultat(apercu: Apercu, langue: LangueApp, ouvrir: () -> Unit) {
    val libelles = if (langue == LangueApp.FR) Libelles.FR else Libelles.AR
    CarteBlanche(Modifier.fillMaxWidth().padding(horizontal = 16.dp), onClick = ouvrir) {
        // Les pastilles passent à la ligne plutôt que de se tasser à côté d'un long nom de ministère.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ministere(apercu, langue)?.let { Pastille(it) }
            Pastille(libelles.audience(apercu.audience), Couleurs.fond, Couleurs.texteDoux)
        }
        Text(titre(apercu, langue), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    }
}

/**
 * « La réponse en bref » (recherche évidente) : une phrase modèle et les faits essentiels de la fiche, repris tels
 * quels (voir [recapitulatif]) ; la fiche complète reste à un geste. Les lignes de contenu gardent le sens de leur
 * langue (l'arabe de droite à gauche même dans l'interface en français).
 */
@Composable
private fun CarteEnBref(fiche: Fiche, apercu: Apercu, langue: LangueApp, ouvrir: () -> Unit) {
    val r = recapitulatif(fiche, langue)
    val libelles = if (langue == LangueApp.FR) Libelles.FR else Libelles.AR
    val contenuFr = langue == LangueApp.FR && fiche.sectionsFr != null
    val ouvrirLien = ouvreurDeLien()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Couleurs.carte)
            .border(1.dp, Couleurs.trait, RoundedCornerShape(26.dp)),
    ) {
        // Le bandeau bleu : la réponse elle-même, en une phrase.
        Column(
            Modifier.fillMaxWidth().background(Couleurs.primaire).padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Pastille(stringResource(R.string.recap_titre), Couleurs.fond, Couleurs.primaire)
            Text(
                r.phrase ?: titre(apercu, langue),
                fontSize = 20.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (r.phrase != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(titre(apercu, langue), fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp, color = Couleurs.texte)
                    ministere(apercu, langue)?.let { Text(it, fontSize = 13.sp, color = Couleurs.texteDoux) }
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides if (contenuFr) LayoutDirection.Ltr else LayoutDirection.Rtl) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    r.lieu?.let { lieu ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_lieu),
                                contentDescription = if (contenuFr) Libelles.FR.lieu else Libelles.AR.lieu,
                                tint = Couleurs.accent,
                                modifier = Modifier.size(18.dp).padding(top = 1.dp),
                            )
                            Text(lieu, fontSize = 14.sp, lineHeight = 21.sp, color = Couleurs.texte)
                        }
                    }
                    if (r.premieresPieces.isNotEmpty()) {
                        HorizontalDivider(color = Couleurs.trait)
                        Text(
                            if (contenuFr) Libelles.FR.documents else Libelles.AR.documents,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Couleurs.texteDoux,
                        )
                        r.premieresPieces.forEachIndexed { i, piece -> PieceNumerotee(i + 1, piece) }
                        val reste = r.pieces - r.premieresPieces.size
                        if (reste > 0) {
                            Text(stringResource(R.string.pieces_en_plus, reste), fontSize = 13.sp, color = Couleurs.texteDoux)
                        }
                    }
                }
            }
            Button(
                onClick = ouvrir,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Couleurs.accent, contentColor = Couleurs.surAccent),
            ) { Text(stringResource(R.string.voir_fiche), fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            r.enLigne?.let { url ->
                OutlinedButton(onClick = { ouvrirLien(url) }, modifier = Modifier.fillMaxWidth()) { Text(libelles.enLigne) }
            }
        }
    }
}

/** Une pièce de « La réponse en bref », précédée de son numéro dans une pastille bleu clair. */
@Composable
private fun PieceNumerotee(numero: Int, texte: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).background(Couleurs.primaireClaire, CircleShape), contentAlignment = Alignment.Center) {
            Text("$numero", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Couleurs.primaire)
        }
        Text(texte, fontSize = 14.sp, lineHeight = 21.sp, color = Couleurs.texte, modifier = Modifier.weight(1f))
    }
}

/** Dalil après une recherche locale (PRD § 6) : bouton, attente, résultats, ou question gardée hors ligne. */
private fun LazyListScope.partieDalil(
    etat: EtatDalil,
    langue: LangueApp,
    chercher: () -> Unit,
    garder: () -> Unit,
    ouvrir: (FicheDalil) -> Unit,
) {
    val marge = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    when (etat) {
        EtatDalil.Rien -> Unit
        is EtatDalil.Proposer -> item {
            OutlinedButton(onClick = chercher, modifier = marge) {
                Text(stringResource(if (etat.donneesMobiles) R.string.dalil_chercher_mobile else R.string.dalil_chercher))
            }
        }
        EtatDalil.ProposerGarder -> item {
            OutlinedButton(onClick = garder, modifier = marge) { Text(stringResource(R.string.dalil_garder)) }
        }
        EtatDalil.EnCours -> item {
            Column(marge, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.dalil_en_cours))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        EtatDalil.Aucun -> item { Text(stringResource(R.string.dalil_aucun), modifier = marge) }
        is EtatDalil.Erreur -> item {
            Column(marge, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.dalil_erreur, etat.message), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = chercher) { Text(stringResource(R.string.dalil_reessayer)) }
            }
        }
        EtatDalil.Gardee -> item {
            Text(
                stringResource(R.string.dalil_gardee),
                modifier = marge.background(Couleurs.primaireClaire, RoundedCornerShape(20.dp)).padding(16.dp),
            )
        }
        is EtatDalil.Resultats -> {
            item { TitreDeSection(stringResource(R.string.dalil_titre), Modifier.padding(horizontal = 16.dp)) }
            items(etat.fiches, key = { "dalil-" + it.first.id }) { (trouvee, audience) ->
                val apercu = Apercu(trouvee.id, "dalil", trouvee.titreAr, null, trouvee.ministereAr.ifEmpty { null }, audience)
                CarteResultat(apercu, langue) { ouvrir(trouvee) }
            }
        }
    }
}
