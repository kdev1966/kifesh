package com.kdev66.kifesh.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/** Langue de l'interface, choisie dans l'app (arabe ou français), indépendante de celle du téléphone. */
enum class LangueApp(val code: String) {
    AR("ar"),
    FR("fr");

    /** Arabe de Tunisie : chiffres latins (0-9) comme dans les fiches, pas les chiffres arabes orientaux. */
    val locale: Locale get() = if (this == AR) Locale("ar", "TN") else Locale(code)
    val direction: LayoutDirection get() = if (this == AR) LayoutDirection.Rtl else LayoutDirection.Ltr

    companion object {
        /** La langue gardée ; la première fois, celle du téléphone (français s'il est en français, sinon arabe). */
        fun depuis(code: String?, telephone: Locale): LangueApp =
            entries.firstOrNull { it.code == code } ?: if (telephone.language == "fr") FR else AR
    }
}

/**
 * Fournit à l'interface les ressources de [langue] et son sens d'écriture : `stringResource`, la dictée et tout ce qui
 * lit `LocalContext` voient la langue de l'app. Le contexte reste celui de l'activité (lancements d'activités, permissions).
 */
@Composable
fun FournirLangue(langue: LangueApp, contenu: @Composable () -> Unit) {
    val base = LocalContext.current
    val configuration = LocalConfiguration.current
    val (contexte, configurationLangue) = remember(base, configuration, langue) {
        val c = Configuration(configuration).apply {
            setLocale(langue.locale)
            setLayoutDirection(langue.locale)
        }
        val ressources = base.createConfigurationContext(c).resources
        val enveloppe: Context = object : ContextWrapper(base) {
            override fun getResources(): Resources = ressources
        }
        enveloppe to c
    }
    CompositionLocalProvider(
        LocalContext provides contexte,
        LocalConfiguration provides configurationLangue,
        LocalLayoutDirection provides langue.direction,
        content = contenu,
    )
}
