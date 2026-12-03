"""Normalisation de référence de Kifesh (PRD § 5.1).

Le seeder et l'app doivent produire exactement le même texte normalisé, sinon une question ne retrouve plus les
fiches indexées. La référence est darija-core ; l'app en aura un portage Kotlin testé sur des cas générés ici.
"""

from __future__ import annotations

import re
import unicodedata

from darija import Level, normalize, script_ratio, to_arabic


# Lettres propres à Kifesh, unifiées après darija-core : le « g » tunisien ڨ s'écrit aussi ق (« ڨريز » ou « قريز »).
_UNIFICATIONS_KIFESH = str.maketrans({"ڨ": "ق"})


def normaliser_arabe(texte: str) -> str:
    """Arabe et darija : niveau STANDARD de darija-core (sans toucher au lexique dialectal), puis ڨ → ق."""
    return normalize(texte, Level.STANDARD).translate(_UNIFICATIONS_KIFESH).strip()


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


_LATIN = re.compile(r"[A-Za-zÀ-ÿ]")
_PONCTUATION = re.compile(r"[^\w]+")


def texte_fts(texte: str) -> str:
    """Texte indexé par FTS4 (tokenizer `simple`) : chaque mot normalisé selon son écriture, ponctuation retirée.

    Le tokenizer `simple` ne découpe que sur la ponctuation ASCII : on retire nous-mêmes « ، » « ؟ » etc. pour que
    l'index soit identique sur toutes les versions de SQLite d'Android.
    """
    mots = []
    for mot in normaliser_arabe(texte).split():
        mot = normaliser_francais(mot) if _LATIN.search(mot) else mot
        mots.extend(_PONCTUATION.sub(" ", mot).split())
    return " ".join(mots)
