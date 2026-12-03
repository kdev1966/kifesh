package com.kdev66.kifesh

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kdev66.kifesh.ui.EcranFiche
import com.kdev66.kifesh.ui.EcranRecherche
import com.kdev66.kifesh.ui.ModeleProposition

/** Recherche (mots, et sens si le modèle est téléchargé) et écran de fiche, hors ligne (PRD § 12). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val vm: KifeshViewModel = viewModel()
                    val enFrancais = LocalConfiguration.current.locales[0].language == "fr"
                    val fiche = vm.fiche
                    if (fiche != null) {
                        BackHandler(onBack = vm::fermerFiche)
                        EcranFiche(fiche, enFrancais, retour = vm::fermerFiche)
                    } else {
                        EcranRecherche(
                            chargement = vm.chargement,
                            erreur = vm.erreur,
                            question = vm.question,
                            resultats = vm.resultats,
                            lieu = vm.lieu,
                            lieuAPreciser = vm.lieuAPreciser,
                            cas = vm.cas,
                            casProposes = vm.casProposes,
                            telephoneEnFrancais = enFrancais,
                            modele = ModeleProposition(
                                present = vm.modelePresent,
                                etat = vm.telechargement,
                                masquee = vm.propositionModeleMasquee,
                                telecharger = vm::telechargerModele,
                                annuler = vm::annulerTelechargement,
                                masquer = vm::masquerPropositionModele,
                            ),
                            dalil = vm.dalil,
                            changerQuestion = vm::changerQuestion,
                            choisirLieu = vm::choisirLieu,
                            choisirCas = vm::choisirCas,
                            chercher = vm::chercher,
                            ouvrir = vm::ouvrir,
                            chercherDalil = vm::chercherSurDalil,
                            garderDalil = vm::garderPourLeWifi,
                            ouvrirDalil = vm::ouvrirDalil,
                        )
                    }
                }
            }
        }
    }
}
