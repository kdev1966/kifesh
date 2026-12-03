package com.kdev66.kifesh.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Carte blanche aux coins arrondis, bordée d'un trait couleur chaux : le bloc de base de l'interface. */
@Composable
fun CarteBlanche(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contenu: @Composable ColumnScope.() -> Unit,
) {
    val couleurs = CardDefaults.cardColors(containerColor = Couleurs.carte, contentColor = Couleurs.texte)
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    val bord = BorderStroke(1.dp, Couleurs.trait)
    val forme = RoundedCornerShape(20.dp)
    val interieur = @Composable { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = contenu) }
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = forme, colors = couleurs, elevation = elevation, border = bord) { interieur() }
    } else {
        Card(modifier = modifier, shape = forme, colors = couleurs, elevation = elevation, border = bord) { interieur() }
    }
}

/** Petite étiquette arrondie (ministère, public, cas). [uneLigne] : coupée par « … » plutôt que sur plusieurs lignes. */
@Composable
fun Pastille(texte: String, fond: Color = Couleurs.primaireClaire, couleur: Color = Couleurs.primaire, uneLigne: Boolean = false) {
    Text(
        texte,
        color = couleur,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = if (uneLigne) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(fond, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Titre de section, avec une action facultative à l'autre bout. */
@Composable
fun TitreDeSection(texte: String, modifier: Modifier = Modifier) {
    Text(texte, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = modifier)
}

/**
 * Choix entre deux ou trois options en pastilles (langue, lieu) : l'option choisie est pleine.
 * [clair] : sur un fond coloré (en-tête), l'option choisie est blanche.
 */
@Composable
fun Bascule(
    options: List<String>,
    choisie: Int,
    choisir: (Int) -> Unit,
    clair: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val fondBascule = if (clair) Color.White.copy(alpha = 0.18f) else Couleurs.carte
    Row(
        modifier
            .background(fondBascule, RoundedCornerShape(50))
            .then(if (clair) Modifier else Modifier.border(1.dp, Couleurs.trait, RoundedCornerShape(50)))
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, texte ->
            val actif = i == choisie
            val fond = when {
                actif && clair -> Color.White
                actif -> Couleurs.primaire
                else -> Color.Transparent
            }
            val couleur = when {
                actif && clair -> Couleurs.primaire
                actif -> Color.White
                clair -> Color.White
                else -> Couleurs.texteDoux
            }
            Surface(
                onClick = { choisir(i) },
                shape = RoundedCornerShape(50),
                color = fond,
                modifier = Modifier.heightIn(min = 36.dp).semantics { role = Role.Tab; selected = actif },
            ) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(texte, color = couleur, fontSize = 13.sp, fontWeight = if (actif) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

/** Barre de progression arrondie (pièces prêtes). */
@Composable
fun Progression(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 8.dp).background(Color(0xFFEEE8DC), RoundedCornerShape(50))) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .heightIn(min = 8.dp)
                .background(Couleurs.primaire, RoundedCornerShape(50)),
        )
    }
}
