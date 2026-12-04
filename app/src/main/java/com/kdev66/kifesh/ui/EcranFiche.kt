package com.kdev66.kifesh.ui

import com.kdev66.kifesh.EtatVerification
import androidx.compose.material3.TextButton
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import com.kdev66.kifesh.BuildConfig
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kdev66.kifesh.R
import com.kdev66.kifesh.donnees.Apercu
import com.kdev66.kifesh.donnees.Dossier
import com.kdev66.kifesh.donnees.Fiche
import com.kdev66.kifesh.donnees.Sections
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Écran de fiche (PRD § 9), direction A « Chaux et bleu » : en-tête bleu, chiffres clés, pièces à cocher, sections en cartes, fiches
 * proches. Le texte de la source reste tel quel ; la source, les dates et l'avertissement sont toujours en bas.
 * La langue du contenu se choisit à part de celle de l'interface (une fiche peut n'exister qu'en arabe).
 */
@Composable
fun EcranFiche(
    fiche: Fiche,
    langue: LangueApp,
    dossier: Dossier?,
    proches: List<Apercu>,
    basculerPiece: (Int, Int) -> Unit,
    ouvrir: (String) -> Unit,
    retour: () -> Unit,
    verification: EtatVerification = EtatVerification.Rien,
    verifier: () -> Unit = {},
) {
    var francais by rememberSaveable(fiche.id) { mutableStateOf(langue == LangueApp.FR && fiche.sectionsFr != null) }
    val libelles = if (francais) Libelles.FR else Libelles.AR
    val sections = if (francais) fiche.sectionsFr!! else fiche.sectionsAr
    val titre = if (francais) fiche.titreFr ?: fiche.titreAr else fiche.titreAr
    val ministere = if (francais) fiche.ministereFr ?: fiche.ministereAr else fiche.ministereAr
    val note = if (francais) fiche.noteFr ?: fiche.noteAr else fiche.noteAr ?: fiche.noteFr
    val direction = if (francais) LayoutDirection.Ltr else LayoutDirection.Rtl
    val ouvrirLien = ouvreurDeLien()
    IconesClairesDansLaBarreDEtat()

    Column(Modifier.fillMaxSize().background(Couleurs.fond)) {
        // Bande bleue fixe sous la barre d'état : les icônes blanches restent lisibles quand l'en-tête défile.
        Spacer(Modifier.fillMaxWidth().background(Couleurs.primaire).windowInsetsTopHeight(WindowInsets.statusBars))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                EnTeteFiche(titre, ministere, libelles.audience(fiche.audience), direction, retour) {
                    if (fiche.sectionsFr != null) {
                        Bascule(listOf("عربي", "Français"), if (francais) 1 else 0, { francais = it == 1 }, clair = true)
                    }
                }
            }
            item { ChiffresCles(sections, libelles, direction) }
            item {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        fiche.serviceEnLigne?.let { url ->
                            Button(
                                onClick = { ouvrirLien(url) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Couleurs.accent, contentColor = Couleurs.surAccent),
                            ) { Text(libelles.enLigne, fontWeight = FontWeight.SemiBold) }
                        }
                        note?.let {
                            Column(
                                Modifier.fillMaxWidth().background(Couleurs.accentClair, RoundedCornerShape(20.dp)).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(libelles.note, fontWeight = FontWeight.SemiBold, color = Couleurs.accentFonce, fontSize = 13.sp)
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (sections.documents.isNotEmpty()) {
                            CartePieces(libelles.documents, sections.documents, dossier, francais, basculerPiece)
                        }
                        SectionsDeFiche(sections, libelles)
                    }
                }
            }
            if (proches.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TitreDeSection(stringResource(R.string.fiches_proches), Modifier.padding(horizontal = 16.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(proches, key = { it.id }) { apercu ->
                                CarteBlanche(Modifier.width(220.dp), onClick = { ouvrir(apercu.id) }) {
                                    ministere(apercu, langue)?.let { Pastille(it) }
                                    Text(titre(apercu, langue), fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            item { PiedDeFiche(fiche, libelles, direction, ouvrirLien, verification, verifier) }
        }
        BarreDeFiche(fiche, sections, francais, dossier?.coches, ouvrirLien)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnTeteFiche(
    titre: String,
    ministere: String?,
    audience: String,
    direction: LayoutDirection,
    retour: () -> Unit,
    bascule: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Couleurs.primaire, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = retour) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.retour), tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            bascule()
        }
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Column(Modifier.fillMaxWidth().padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(titre, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ministere?.let { Pastille(it, Color.White.copy(alpha = 0.18f), Color.White) }
                    Pastille(audience, Couleurs.accent, Couleurs.surAccent)
                }
            }
        }
    }
}

/** Pièces, délai et frais en un coup d'œil ; seulement ceux que la source donne. */
@Composable
private fun ChiffresCles(sections: Sections, libelles: Libelles, direction: LayoutDirection) {
    val chiffres = buildList {
        if (sections.documents.isNotEmpty()) add(Triple(R.drawable.ic_pieces, libelles.documents, sections.documents.size.toString()))
        delaiCourt(sections.delai)?.let { add(Triple(R.drawable.ic_delai, libelles.delai, it)) }
        if (sections.etapes.isNotEmpty()) add(Triple(R.drawable.ic_dossier, libelles.etapes, sections.etapes.size.toString()))
    }
    if (chiffres.isEmpty()) return
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(chiffres) { i, (icone, libelle, valeur) ->
                // Pièces en bleu, délai en terracotta, étapes en sable : chaque chiffre a sa pastille.
                val (fond, trait) = listOf(
                    Couleurs.primaireClaire to Couleurs.primaire,
                    Couleurs.accentClair to Couleurs.accent,
                    Couleurs.teintes[1],
                )[i % 3]
                CarteBlanche(Modifier.width(132.dp)) {
                    Box(Modifier.size(36.dp).background(fond, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(icone), contentDescription = null, tint = trait, modifier = Modifier.size(20.dp))
                    }
                    Text(valeur, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Couleurs.texte)
                    Text(libelle, fontSize = 12.sp, color = Couleurs.texteDoux, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Pièces à fournir, à cocher au fur et à mesure ; la progression est gardée dans « Mes dossiers ». */
@Composable
private fun CartePieces(titre: String, pieces: List<String>, dossier: Dossier?, francais: Boolean, basculer: (Int, Int) -> Unit) {
    val coches = dossier?.coches.orEmpty().filter { it < pieces.size }
    CarteBlanche(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titre, fontWeight = FontWeight.SemiBold, color = Couleurs.primaire, modifier = Modifier.weight(1f))
            Text(
                if (francais) "${coches.size}/${pieces.size} prêtes" else "${coches.size}/${pieces.size} جاهزة",
                fontSize = 13.sp,
                color = Couleurs.texteDoux,
            )
        }
        Progression(coches.size.toFloat() / pieces.size)
        pieces.forEachIndexed { i, piece ->
            val cochee = i in coches
            Row(
                Modifier.fillMaxWidth().clickable { basculer(i, pieces.size) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = cochee,
                    onCheckedChange = { basculer(i, pieces.size) },
                    colors = CheckboxDefaults.colors(checkedColor = Couleurs.primaire),
                )
                Text(
                    piece,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (cochee) Couleurs.texteDoux else Couleurs.texte,
                    textDecoration = if (cochee) TextDecoration.LineThrough else null,
                )
            }
        }
    }
}

@Composable
private fun SectionsDeFiche(sections: Sections, libelles: Libelles) {
    Liste(libelles.conditions, sections.conditions)
    Liste(libelles.etapes, sections.etapes, numerotee = true)
    Paragraphe(libelles.lieu, sections.lieu)
    Paragraphe(libelles.delai, sections.delai)
    Paragraphe(libelles.frais, sections.frais)
    Liste(libelles.textesDeLoi, sections.textesDeLoi)
}

@Composable
private fun Liste(titre: String, elements: List<String>, numerotee: Boolean = false) {
    if (elements.isEmpty()) return
    CarteBlanche(Modifier.fillMaxWidth()) {
        Text(titre, fontWeight = FontWeight.SemiBold, color = Couleurs.primaire)
        elements.forEachIndexed { i, texte ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (numerotee) {
                    Box(Modifier.size(24.dp).background(Couleurs.primaireClaire, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Couleurs.primaire)
                    }
                } else {
                    Text("•", color = Couleurs.primaire, fontWeight = FontWeight.Bold)
                }
                Text(texte, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Paragraphe(titre: String, texte: String) {
    if (texte.isBlank()) return
    CarteBlanche(Modifier.fillMaxWidth()) {
        Text(titre, fontWeight = FontWeight.SemiBold, color = Couleurs.primaire)
        Text(texte, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PiedDeFiche(
    fiche: Fiche,
    libelles: Libelles,
    direction: LayoutDirection,
    ouvrir: (String) -> Unit,
    verification: EtatVerification,
    verifier: () -> Unit,
) {
    // Les textes de vérification sont dans la langue de l'interface : ils en gardent le sens d'écriture.
    val sensInterface = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Lien("${libelles.source} : ${fiche.sourceUrl}") { ouvrir(fiche.sourceUrl) }
            fiche.sources.filter { it != fiche.sourceUrl }.forEach { url ->
                Lien("${libelles.autresSources} : $url") { ouvrir(url) }
            }
            val dates = listOfNotNull(
                fiche.dateContenu?.let { "${libelles.dateContenu} : ${dateDuContenu(fiche.source, it)}" },
                "${libelles.dateCollecte} : ${date(fiche.dateCollecte)}",
            )
            Text(dates.joinToString(" · "), fontSize = 12.sp, color = Couleurs.texteDoux)
            // Fiche Dalil : relue à la demande sur dalil.gov.tn ; les autres changent avec l'application (PRD § 6).
            CompositionLocalProvider(LocalLayoutDirection provides sensInterface) {
                Column(Modifier.fillMaxWidth()) {
                    if (fiche.source == "dalil") {
                        if (verification == EtatVerification.EnCours) {
                            MessageVerification(verification)
                        } else {
                            TextButton(onClick = verifier, contentPadding = PaddingValues(0.dp)) {
                                Text(stringResource(R.string.fiche_verifier), fontSize = 13.sp)
                            }
                            MessageVerification(verification, fiche = true)
                        }
                    } else {
                        Text(stringResource(R.string.fiche_avec_app), fontSize = 12.sp, color = Couleurs.texteDoux)
                    }
                }
            }
            Text(libelles.avertissement, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            CompositionLocalProvider(LocalLayoutDirection provides sensInterface) { BoutonSignaler(fiche) }
        }
    }
}

/** « Signaler une erreur » : un e-mail prêt à envoyer, avec de quoi retrouver la fiche. */
@Composable
private fun BoutonSignaler(fiche: Fiche) {
    val contexte = LocalContext.current
    val interfaceFr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val sansMessagerie = stringResource(R.string.signaler_sans_messagerie, Partage.ADRESSE_SIGNALEMENT)
    TextButton(
        onClick = {
            val (objet, corps) = Partage.signalement(fiche, BuildConfig.VERSION_NAME, interfaceFr)
            if (!Partage.signaler(contexte, objet, corps)) Toast.makeText(contexte, sansMessagerie, Toast.LENGTH_LONG).show()
        },
        contentPadding = PaddingValues(0.dp),
    ) {
        Icon(painterResource(R.drawable.ic_signaler), contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.signaler_erreur), fontSize = 13.sp)
    }
}

/**
 * Barre du bas, toujours à portée de pouce : le texte officiel, l'envoi direct à WhatsApp s'il est installé, et le menu
 * de partage d'Android (Messenger, SMS…). Le message reprend les pièces et leur état si la personne suit un dossier.
 */
@Composable
private fun BarreDeFiche(fiche: Fiche, sections: Sections, francais: Boolean, coches: Set<Int>?, ouvrir: (String) -> Unit) {
    val contexte = LocalContext.current
    val choisir = stringResource(R.string.partager)
    val whatsapp = remember { Partage.whatsappInstalle(contexte) }
    fun message() = Partage.texte(fiche, sections, francais, coches?.filter { it < sections.documents.size }?.toSet())
    Surface(color = Couleurs.carte, shadowElevation = 8.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { ouvrir(fiche.sourceUrl) }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.texte_officiel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (whatsapp != null) {
                Button(
                    onClick = { Partage.envoyer(contexte, message(), choisir, whatsapp) },
                    colors = ButtonDefaults.buttonColors(containerColor = VERT_WHATSAPP, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_message), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp")
                }
            }
            OutlinedButton(
                onClick = { Partage.envoyer(contexte, message(), choisir) },
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = choisir, modifier = Modifier.size(18.dp))
                if (whatsapp == null) {
                    Spacer(Modifier.width(6.dp))
                    Text(choisir)
                }
            }
        }
    }
}

/** Vert foncé de WhatsApp, assez sombre pour un texte blanc lisible. */
private val VERT_WHATSAPP = Color(0xFF128C7E)

@Composable
private fun Lien(texte: String, ouvrir: () -> Unit) {
    Text(
        texte,
        fontSize = 12.sp,
        textDecoration = TextDecoration.Underline,
        color = Couleurs.primaire,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(onClick = ouvrir),
    )
}

private val FORMAT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(ZoneOffset.UTC)

internal fun date(secondes: Long): String = FORMAT_DATE.format(Instant.ofEpochSecond(secondes))

/** Le guide de l'Intérieur n'est daté qu'à l'année (2013). */
private fun dateDuContenu(source: String, secondes: Long): String =
    if (source == "interieur") Instant.ofEpochSecond(secondes).atZone(ZoneOffset.UTC).year.toString() else date(secondes)

@Composable
fun ouvreurDeLien(): (String) -> Unit {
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

/**
 * Icônes blanches dans la barre d'état tant que la fiche (en-tête bleu) est affichée ; les icônes sombres
 * reviennent en la quittant. La vue garde l'activité comme contexte (LocalContext est remplacé pour la langue).
 */
@Composable
private fun IconesClairesDansLaBarreDEtat() {
    val vue = LocalView.current
    if (vue.isInEditMode) return
    DisposableEffect(vue) {
        var c = vue.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        val fenetre = (c as? Activity)?.window
        val controleur = fenetre?.let { WindowCompat.getInsetsController(it, vue) }
        val avant = controleur?.isAppearanceLightStatusBars
        controleur?.isAppearanceLightStatusBars = false
        onDispose { if (avant != null) controleur.isAppearanceLightStatusBars = avant }
    }
}
