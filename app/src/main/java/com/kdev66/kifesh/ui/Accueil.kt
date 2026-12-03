package com.kdev66.kifesh.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.Essentielle
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.Dossier

/** Bienvenue et choix de la langue de l'interface. */
@Composable
fun EnTeteAccueil(langue: LangueApp, changerLangue: (LangueApp) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.accueil_bienvenue), fontSize = 13.sp, color = Couleurs.texteDoux)
            Text(stringResource(R.string.app_name), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Couleurs.sarcelle)
        }
        SelecteurLangue(langue, changerLangue)
    }
}

/** « العربية | Français » ; chaque option est écrite dans sa propre langue. */
@Composable
fun SelecteurLangue(langue: LangueApp, changer: (LangueApp) -> Unit, clair: Boolean = false) {
    Bascule(
        options = listOf("العربية", "Français"),
        choisie = if (langue == LangueApp.AR) 0 else 1,
        choisir = { changer(if (it == 0) LangueApp.AR else LangueApp.FR) },
        clair = clair,
    )
}

/**
 * La carte principale : le grand micro (on parle avant d'écrire), la langue de la dictée, et le champ pour écrire.
 * Pendant l'écoute, le halo bat et la carte propose de finir ou d'annuler.
 */
@Composable
fun CarteMicro(dictee: Dictee, dicter: () -> Unit, actif: Boolean, champ: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Couleurs.sarcelle, contentColor = Color.White),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(R.string.accueil_question),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (dictee.disponible) {
                GrandMicro(ecoute = dictee.ecoute, actif = actif, onClick = { if (dictee.ecoute) dictee.finir() else dicter() })
                Text(
                    stringResource(if (dictee.ecoute) R.string.voix_ecoute_court else R.string.micro_appuyer),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.92f),
                )
                EtatDictee(dictee, surFonce = true)
            }
            champ()
            Text(stringResource(R.string.accueil_hors_ligne), fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/** Le micro de la direction B : un bouton rond ambre dans deux halos ; les halos battent pendant l'écoute. */
@Composable
private fun GrandMicro(ecoute: Boolean, actif: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "halo")
    val pulsation by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulsation",
    )
    val echelle = if (ecoute) pulsation else 1f
    val description = stringResource(if (ecoute) R.string.voix_arreter else R.string.voix_bouton)
    Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(150.dp).scale(echelle).background(Color.White.copy(alpha = 0.10f), CircleShape))
        Box(Modifier.size(118.dp).scale(echelle).background(Color.White.copy(alpha = 0.16f), CircleShape))
        Surface(
            onClick = onClick,
            enabled = actif,
            shape = CircleShape,
            color = if (ecoute) Color.White else Couleurs.ambre,
            shadowElevation = 6.dp,
            modifier = Modifier.size(88.dp).semantics { contentDescription = description },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_micro),
                    contentDescription = null,
                    tint = if (ecoute) Couleurs.sarcelle else Couleurs.surAmbre,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }
}

private fun iconeSituation(cle: String) = when (cle) {
    "naissance" -> R.drawable.ic_situation_naissance
    "mariage" -> R.drawable.ic_situation_mariage
    "voyage" -> R.drawable.ic_situation_voyage
    "perte" -> R.drawable.ic_situation_perte
    "voiture" -> R.drawable.ic_situation_voiture
    else -> R.drawable.ic_situation_etudes
}

/** Carrousel « Selon votre situation » : chaque carte lance la recherche de sa situation. */
@Composable
fun CarrouselSituations(langue: LangueApp, choisir: (Situation) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TitreDeSection(stringResource(R.string.situations_titre), Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Raccourcis.situations, key = { it.cle }) { s ->
                val (fond, trait) = Couleurs.teintes[Raccourcis.situations.indexOf(s) % Couleurs.teintes.size]
                Card(
                    onClick = { choisir(s) },
                    modifier = Modifier.width(124.dp).heightIn(min = 120.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = fond, contentColor = Couleurs.texte),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(Modifier.size(40.dp).background(Color.White, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                            Icon(painterResource(iconeSituation(s.cle)), contentDescription = null, tint = trait, modifier = Modifier.size(22.dp))
                        }
                        Text(if (langue == LangueApp.FR) s.fr else s.ar, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Carrousel « Démarches essentielles » : titre, ministère, nombre de pièces et délai lus dans la fiche. */
@Composable
fun CarrouselEssentielles(liste: List<Essentielle>, langue: LangueApp, ouvrir: (String) -> Unit) {
    if (liste.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TitreDeSection(stringResource(R.string.essentielles_titre), Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(liste, key = { it.apercu.id }) { e ->
                CarteBlanche(Modifier.width(240.dp), onClick = { ouvrir(e.apercu.id) }) {
                    ministere(e.apercu, langue)?.let { Pastille(it) }
                    Text(
                        titre(e.apercu, langue),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 21.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.heightIn(min = 63.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (e.resume.pieces > 0) Pastille(stringResource(R.string.n_pieces, e.resume.pieces), Couleurs.fond, Couleurs.texteDoux)
                        e.resume.delai?.let { Pastille(it, Couleurs.fond, Couleurs.texteDoux) }
                    }
                }
            }
        }
    }
}

/** Le dossier le plus récent : où en est la personne dans ses pièces. */
@Composable
fun CarteDossier(apercu: Apercu, dossier: Dossier, langue: LangueApp, ouvrir: () -> Unit, modifier: Modifier = Modifier) {
    CarteBlanche(modifier, onClick = ouvrir) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.ic_dossier), contentDescription = null, tint = Couleurs.sarcelle, modifier = Modifier.size(22.dp))
            Text(
                titre(apercu, langue),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Progression(dossier.fraction)
        Text(
            stringResource(R.string.pieces_pretes, dossier.coches.size, dossier.total),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Couleurs.ambreFonce,
        )
    }
}

/** Titre d'une fiche dans la langue de l'interface, l'arabe à défaut de traduction. */
fun titre(apercu: Apercu, langue: LangueApp) = if (langue == LangueApp.FR) apercu.titreFr ?: apercu.titreAr else apercu.titreAr

/** Ministère dans la langue de l'interface, l'arabe à défaut de traduction ; `null` si la fiche n'en a pas. */
fun ministere(apercu: Apercu, langue: LangueApp) = if (langue == LangueApp.FR) apercu.ministereFr ?: apercu.ministereAr else apercu.ministereAr

@Composable
fun PiedAccueil() {
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(R.string.accueil_pied),
        style = MaterialTheme.typography.bodySmall,
        color = Couleurs.texteDoux,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    )
}
