package com.kdev66.kifesh

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kdev66.kifesh.ui.ActionsRecherche
import com.kdev66.kifesh.ui.Couleurs
import com.kdev66.kifesh.ui.EcranDossiers
import com.kdev66.kifesh.ui.EcranFiche
import com.kdev66.kifesh.ui.EcranRecherche
import com.kdev66.kifesh.ui.DonneesReglages
import com.kdev66.kifesh.ui.EcranReglages
import com.kdev66.kifesh.ui.EtatRecherche
import com.kdev66.kifesh.ui.FournirLangue
import com.kdev66.kifesh.ui.KifeshTheme
import com.kdev66.kifesh.ui.ModeleProposition

/** Accueil et recherche, « Mes dossiers », réglages, et l'écran de fiche par-dessus ; hors ligne (PRD § 12). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val vm: KifeshViewModel = viewModel()
            FournirLangue(vm.langue) {
                KifeshTheme {
                    val modele = ModeleProposition(
                        present = vm.modelePresent,
                        etat = vm.telechargement,
                        masquee = vm.propositionModeleMasquee,
                        telecharger = vm::telechargerModele,
                        annuler = vm::annulerTelechargement,
                        masquer = vm::masquerPropositionModele,
                    )
                    val fiche = vm.fiche
                    if (fiche != null) {
                        BackHandler(onBack = vm::fermerFiche)
                        EcranFiche(
                            fiche = fiche,
                            langue = vm.langue,
                            dossier = vm.dossierFiche,
                            proches = vm.resultats.orEmpty().filter { it.id != fiche.id }.take(6),
                            basculerPiece = vm::basculerPiece,
                            ouvrir = vm::ouvrir,
                            retour = vm::fermerFiche,
                            verification = vm.verificationFiche,
                            verifier = vm::verifierFiche,
                        )
                    } else {
                        Onglets(vm, modele)
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Onglets(vm: KifeshViewModel, modele: ModeleProposition) {
    var onglet by rememberSaveable { mutableIntStateOf(0) }
    if (onglet != 0) BackHandler { onglet = 0 }
    Scaffold(
        containerColor = Couleurs.fond,
        bottomBar = {
            NavigationBar(containerColor = Couleurs.carte) {
                val couleurs = NavigationBarItemDefaults.colors(
                    selectedIconColor = Couleurs.sarcelle,
                    selectedTextColor = Couleurs.sarcelle,
                    indicatorColor = Couleurs.sarcelleClaire,
                )
                listOf(
                    R.string.onglet_accueil to Icone.Vecteur(Icons.Filled.Home),
                    R.string.onglet_dossiers to Icone.Dessin(R.drawable.ic_dossier),
                    R.string.onglet_reglages to Icone.Vecteur(Icons.Filled.Settings),
                ).forEachIndexed { i, (libelle, icone) ->
                    NavigationBarItem(
                        selected = onglet == i,
                        onClick = { onglet = i },
                        icon = {
                            when (icone) {
                                is Icone.Vecteur -> Icon(icone.image, contentDescription = null)
                                is Icone.Dessin -> Icon(painterResource(icone.id), contentDescription = null, modifier = Modifier.size(24.dp))
                            }
                        },
                        label = { Text(stringResource(libelle)) },
                        colors = couleurs,
                    )
                }
            }
        },
    ) { marges ->
        Box(Modifier.fillMaxSize().padding(marges)) {
            when (onglet) {
                0 -> EcranRecherche(
                    etat = EtatRecherche(
                        chargement = vm.chargement,
                        erreur = vm.erreur,
                        question = vm.question,
                        resultats = vm.resultats,
                        lieu = vm.lieu,
                        lieuAPreciser = vm.lieuAPreciser,
                        cas = vm.cas,
                        casProposes = vm.casProposes,
                        dalil = vm.dalil,
                        essentielles = vm.essentielles,
                        dernierDossier = vm.mesDossiers.firstOrNull(),
                        ficheEnBref = vm.ficheEnBref,
                    ),
                    actions = ActionsRecherche(
                        changerQuestion = vm::changerQuestion,
                        chercher = vm::chercher,
                        effacer = vm::effacer,
                        chercherSituation = vm::chercherSituation,
                        choisirLieu = vm::choisirLieu,
                        choisirCas = vm::choisirCas,
                        ouvrir = vm::ouvrir,
                        chercherDalil = vm::chercherSurDalil,
                        garderDalil = vm::garderPourLeWifi,
                        ouvrirDalil = vm::ouvrirDalil,
                        changerLangue = vm::changerLangue,
                    ),
                    langue = vm.langue,
                    modele = modele,
                )
                1 -> EcranDossiers(vm.mesDossiers, vm.langue, vm::ouvrir)
                else -> EcranReglages(
                    vm.langue, vm::changerLangue, vm.lieu, vm::choisirLieu, modele,
                    DonneesReglages(vm.donnees, vm.derniereVerification, vm.verificationDonnees, vm::chargerDonnees, vm::verifierDonnees),
                )
            }
        }
    }
}

private sealed interface Icone {
    class Vecteur(val image: ImageVector) : Icone
    class Dessin(val id: Int) : Icone
}
