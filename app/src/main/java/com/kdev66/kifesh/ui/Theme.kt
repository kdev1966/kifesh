package com.kdev66.kifesh.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kdev66.kifesh.R

/**
 * Charte « Chaux et bleu » (direction A des maquettes) : le bleu des portes de Sidi Bou Saïd, un fond de chaux,
 * la terracotta en accent. Les noms disent le rôle (primaire, accent), pas la teinte.
 */
object Couleurs {
    val primaire = Color(0xFF1E4D8F)
    val primaireClaire = Color(0xFFE3ECF8)
    val primaireFoncee = Color(0xFF123562)
    val accent = Color(0xFFB4462B)
    val surAccent = Color(0xFFFFFFFF)
    val accentClair = Color(0xFFFBE7DF)
    val accentFonce = Color(0xFF7A2E1B)
    val fond = Color(0xFFF6F3EC)
    val carte = Color(0xFFFFFFFF)
    val texte = Color(0xFF172033)
    val texteDoux = Color(0xFF5B6577)
    val trait = Color(0xFFE2DCCF)

    /** Teintes des cartes de situation et des chiffres clés : fond clair et trait foncé, contraste suffisant. */
    val teintes = listOf(
        Color(0xFFFBE7DF) to Color(0xFFB4462B),
        Color(0xFFF3E6C8) to Color(0xFF7A5410),
        Color(0xFFE3ECF8) to Color(0xFF1E4D8F),
        Color(0xFFE6EFE0) to Color(0xFF3F6B2A),
        Color(0xFFF5E3F0) to Color(0xFF7D3069),
        Color(0xFFE8E4F8) to Color(0xFF4B3A9A),
    )
}

private val schema = lightColorScheme(
    primary = Couleurs.primaire,
    onPrimary = Color.White,
    primaryContainer = Couleurs.primaireClaire,
    onPrimaryContainer = Couleurs.primaireFoncee,
    secondary = Couleurs.accent,
    onSecondary = Couleurs.surAccent,
    secondaryContainer = Couleurs.accentClair,
    onSecondaryContainer = Couleurs.accentFonce,
    tertiary = Color(0xFF7A5410),
    tertiaryContainer = Color(0xFFF3E6C8),
    onTertiaryContainer = Color(0xFF3D2A08),
    background = Couleurs.fond,
    onBackground = Couleurs.texte,
    surface = Couleurs.fond,
    onSurface = Couleurs.texte,
    surfaceVariant = Color(0xFFEDE8DD),
    onSurfaceVariant = Couleurs.texteDoux,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFFAF8F3),
    surfaceContainerHighest = Color(0xFFF1EDE4),
    outline = Color(0xFFC9C1B0),
    outlineVariant = Couleurs.trait,
)

private val formes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

/** Readex Pro, une seule police pour l'arabe et le français (police variable embarquée : l'app reste hors ligne). */
@OptIn(ExperimentalTextApi::class)
private val readexPro = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { poids ->
        Font(R.font.readex_pro, poids, variationSettings = FontVariation.Settings(FontVariation.weight(poids.weight)))
    },
)

private val typographie = Typography().let { t ->
    fun TextStyle.readex() = copy(fontFamily = readexPro)
    Typography(
        displayLarge = t.displayLarge.readex(),
        displayMedium = t.displayMedium.readex(),
        displaySmall = t.displaySmall.readex(),
        headlineLarge = t.headlineLarge.readex(),
        headlineMedium = t.headlineMedium.readex(),
        headlineSmall = t.headlineSmall.readex(),
        titleLarge = t.titleLarge.readex(),
        titleMedium = t.titleMedium.readex(),
        titleSmall = t.titleSmall.readex(),
        bodyLarge = t.bodyLarge.readex(),
        bodyMedium = t.bodyMedium.readex(),
        bodySmall = t.bodySmall.readex(),
        labelLarge = t.labelLarge.readex(),
        labelMedium = t.labelMedium.readex(),
        labelSmall = t.labelSmall.readex(),
    )
}

@Composable
fun KifeshTheme(contenu: @Composable () -> Unit) {
    MaterialTheme(colorScheme = schema, shapes = formes, typography = typographie, content = contenu)
}
