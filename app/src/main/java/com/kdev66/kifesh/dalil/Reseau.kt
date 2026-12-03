package com.kdev66.kifesh.dalil

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Le réseau du moment, pour choisir ce que l'app fait d'une recherche manquée (PRD § 6). */
enum class Reseau {
    AUCUN,
    /** Wi-Fi ou autre réseau non facturé : Dalil est interrogé sans demander. */
    LIBRE,
    /** Données mobiles : rien d'automatique, un bouton explicite. */
    FACTURE;

    companion object {
        fun actuel(context: Context): Reseau {
            val gestionnaire = context.getSystemService(ConnectivityManager::class.java) ?: return AUCUN
            val capacites = gestionnaire.getNetworkCapabilities(gestionnaire.activeNetwork) ?: return AUCUN
            if (!capacites.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                !capacites.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            ) {
                return AUCUN
            }
            return if (capacites.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) LIBRE else FACTURE
        }
    }
}
