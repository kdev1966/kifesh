"""Normalisation de référence de Kifesh (PRD § 5.1).

Le seeder et l'app doivent produire exactement le même texte normalisé, sinon une question ne retrouve plus les
fiches indexées. La référence est darija-core ; l'app en aura un portage Kotlin testé sur des cas générés ici.
"""

from __future__ import annotations

import unicodedata

from darija import Level, normalize, script_ratio, to_arabic


def normaliser_arabe(texte: str) -> str:
    """Arabe et darija : niveau STANDARD de darija-core (sans toucher au lexique dialectal)."""
    return normalize(texte, Level.STANDARD).strip()


def normaliser_francais(texte: str) -> str:
    """Français : minuscules, sans accents, espaces réduits."""
    decompose = unicodedata.normalize("NFD", texte.casefold())
    sans_accents = "".join(c for c in decompose if not unicodedata.combining(c))
    return " ".join(sans_accents.split())


def variantes_question(texte: str) -> list[str]:
    """Les formes normalisées d'une question, à chercher toutes.

    En lettres arabes : une seule forme. En lettres latines, on ne devine pas la langue : `is_arabizi` de darija-core
    ne reconnaît que l'arabizi à chiffres (« n5arej »), pas « kifesh nkharej ». On garde donc la lecture française et
    la transcription en arabe ; la recherche essaie les deux.
    """
    ratio = script_ratio(texte)
    if ratio.get("arabic", 0.0) >= ratio.get("latin", 0.0):
        return [normaliser_arabe(texte)]
    francais = normaliser_francais(texte)
    arabe = normaliser_arabe(to_arabic(texte))
    return [francais, arabe] if arabe and arabe != francais else [francais]
