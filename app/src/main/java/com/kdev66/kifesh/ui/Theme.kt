package com.kdev66.kifesh.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Couleurs de Kifesh : la sarcelle et l'ambre de l'icône, des fonds clairs, des teintes douces pour les cartes. */
object Couleurs {
    val sarcelle = Color(0xFF0F5E57)
    val sarcelleClaire = Color(0xFFE4F0ED)
    val sarcelleFoncee = Color(0xFF0A3A35)
    val ambre = Color(0xFFF2A516)
    val surAmbre = Color(0xFF2A1C02)
    val ambreClair = Color(0xFFFDF1D8)
    val ambreFonce = Color(0xFF7A4F00)
    val fond = Color(0xFFF4F6F5)
    val carte = Color(0xFFFFFFFF)
    val texte = Color(0xFF12201E)
    val texteDoux = Color(0xFF4A5A57)
    val trait = Color(0xFFDDE5E2)

    /** Teintes des cartes de situation et des chiffres clés : fond clair et trait foncé, contraste suffisant. */
    val teintes = listOf(
        Color(0xFFFDEBDD) to Color(0xFF9A4518),
        Color(0xFFF5E3F0) to Color(0xFF7D3069),
        Color(0xFFDDEBFB) to Color(0xFF1F5FA8),
        Color(0xFFFBF0D2) to Color(0xFF7A4F00),
        Color(0xFFE0F1EA) to Color(0xFF0F5E57),
        Color(0xFFE8E4F8) to Color(0xFF4B3A9A),
    )
}

private val schema = lightColorScheme(
    primary = Couleurs.sarcelle,
    onPrimary = Color.White,
    primaryContainer = Couleurs.sarcelleClaire,
    onPrimaryContainer = Couleurs.sarcelleFoncee,
    secondary = Couleurs.ambre,
    onSecondary = Couleurs.surAmbre,
    secondaryContainer = Couleurs.ambreClair,
    onSecondaryContainer = Couleurs.ambreFonce,
    tertiary = Color(0xFF1F5FA8),
    tertiaryContainer = Color(0xFFDDEBFB),
    onTertiaryContainer = Color(0xFF0E2E57),
    background = Couleurs.fond,
    onBackground = Couleurs.texte,
    surface = Couleurs.fond,
    onSurface = Couleurs.texte,
    surfaceVariant = Color(0xFFE8EEEC),
    onSurfaceVariant = Couleurs.texteDoux,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF7F9F8),
    surfaceContainerHighest = Color(0xFFEEF3F1),
    outline = Color(0xFFB9C7C3),
    outlineVariant = Couleurs.trait,
)

private val formes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun KifeshTheme(contenu: @Composable () -> Unit) {
    MaterialTheme(colorScheme = schema, shapes = formes, content = contenu)
}
