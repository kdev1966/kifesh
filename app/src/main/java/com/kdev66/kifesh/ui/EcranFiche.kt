package com.kdev66.kifesh.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.Sections
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Écran de fiche (PRD § 9) : texte de la source tel quel, note de mise à jour à part, bouton « Faire en ligne »,
 * pied toujours visible avec la source, les dates et l'avertissement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EcranFiche(fiche: Fiche, telephoneEnFrancais: Boolean, retour: () -> Unit) {
    var francais by rememberSaveable(fiche.id) { mutableStateOf(telephoneEnFrancais && fiche.sectionsFr != null) }
    val libelles = if (francais) Libelles.FR else Libelles.AR
    val sections = if (francais) fiche.sectionsFr!! else fiche.sectionsAr
    val titre = if (francais) fiche.titreFr ?: fiche.titreAr else fiche.titreAr
    val ministere = if (francais) fiche.ministereFr ?: fiche.ministereAr else fiche.ministereAr
    val note = if (francais) fiche.noteFr ?: fiche.noteAr else fiche.noteAr ?: fiche.noteFr

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = retour) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.retour))
                    }
                },
                actions = {
                    if (fiche.sectionsFr != null) {
                        FilterChip(selected = !francais, onClick = { francais = false }, label = { Text("عربي") })
                        FilterChip(
                            selected = francais,
                            onClick = { francais = true },
                            label = { Text("Français") },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                },
            )
        },
        bottomBar = { PiedDeFiche(fiche, libelles, if (francais) LayoutDirection.Ltr else LayoutDirection.Rtl) },
    ) { marges ->
        CompositionLocalProvider(LocalLayoutDirection provides if (francais) LayoutDirection.Ltr else LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .padding(marges)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(titre, style = MaterialTheme.typography.headlineSmall)
                listOfNotNull(ministere, fiche.structureAr.takeIf { !francais }).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AssistChip(onClick = {}, label = { Text(libelles.audience(fiche.audience)) })

                if (note != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(libelles.note, style = MaterialTheme.typography.labelLarge)
                            Text(note, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                fiche.serviceEnLigne?.let { url ->
                    val ouvrir = ouvreurDeLien()
                    Button(onClick = { ouvrir(url) }, modifier = Modifier.fillMaxWidth()) { Text(libelles.enLigne) }
                }

                SectionsDeFiche(sections, libelles)
            }
        }
    }
}

@Composable
private fun SectionsDeFiche(sections: Sections, libelles: Libelles) {
    Liste(libelles.conditions, sections.conditions)
    Liste(libelles.documents, sections.documents, numerotee = true)
    Liste(libelles.etapes, sections.etapes, numerotee = true)
    Paragraphe(libelles.lieu, sections.lieu)
    Paragraphe(libelles.delai, sections.delai)
    Paragraphe(libelles.frais, sections.frais)
    Liste(libelles.textesDeLoi, sections.textesDeLoi)
}

@Composable
private fun Liste(titre: String, elements: List<String>, numerotee: Boolean = false) {
    if (elements.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titre, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        elements.forEachIndexed { i, texte ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (numerotee) "${i + 1}." else "•", style = MaterialTheme.typography.bodyLarge)
                Text(texte, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun Paragraphe(titre: String, texte: String) {
    if (texte.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titre, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(texte, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PiedDeFiche(fiche: Fiche, libelles: Libelles, direction: LayoutDirection) {
    val ouvrir = ouvreurDeLien()
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider()
                Lien("${libelles.source} : ${fiche.sourceUrl}") { ouvrir(fiche.sourceUrl) }
                fiche.sources.filter { it != fiche.sourceUrl }.forEach { url ->
                    Lien("${libelles.autresSources} : $url") { ouvrir(url) }
                }
                val dates = listOfNotNull(
                    fiche.dateContenu?.let { "${libelles.dateContenu} : ${dateDuContenu(fiche.source, it)}" },
                    "${libelles.dateCollecte} : ${date(fiche.dateCollecte)}",
                )
                Text(dates.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                Text(libelles.avertissement, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Lien(texte: String, ouvrir: () -> Unit) {
    Text(
        texte,
        style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(onClick = ouvrir),
    )
}

private val FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(ZoneOffset.UTC)

private fun date(secondes: Long): String = FORMAT_DATE.format(Instant.ofEpochSecond(secondes))

/** Le guide de l'Intérieur n'est daté qu'à l'année (2013). */
private fun dateDuContenu(source: String, secondes: Long): String =
    if (source == "interieur") Instant.ofEpochSecond(secondes).atZone(ZoneOffset.UTC).year.toString() else date(secondes)

@Composable
private fun ouvreurDeLien(): (String) -> Unit {
    val uri = LocalUriHandler.current
    return { url ->
        try {
            uri.openUri(url)
        } catch (_: ActivityNotFoundException) {
            // Aucun navigateur : rien à faire, l'adresse reste affichée.
        } catch (_: IllegalArgumentException) {
        }
    }
}
