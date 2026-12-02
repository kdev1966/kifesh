"""Rapport de collecte (PRD § 4, points 7 et 8).

Deux fichiers versionnés dans `seeder/rapports/` :
- `collecte.md`, à relire après chaque collecte ;
- `empreintes.json` (identifiant → content_hash), qui sert à comparer avec la collecte suivante.
"""

from __future__ import annotations

import datetime as dt
import json
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path

from kifesh_seeder.modele import Fiche

SEUIL_BAISSE = 0.9


@dataclass
class Rapport:
    date: dt.datetime
    fiches: list[Fiche]
    alias: int
    dalil_annonces: int
    dalil_rejets: list[str] = field(default_factory=list)
    dalil_doublons: int = 0
    a_relire: list[str] = field(default_factory=list)
    alias_ecartes: list[str] = field(default_factory=list)
    appels_reseau: int = 0

    def empreintes(self) -> dict[str, str]:
        return {f.id: f.content_hash() for f in sorted(self.fiches, key=lambda f: f.id)}

    def par_source(self) -> Counter[str]:
        return Counter(f.source for f in self.fiches)


def baisses(actuel: Counter[str], precedent: dict[str, str]) -> list[str]:
    """Sources qui ont perdu plus de 10 % de leurs fiches depuis la collecte précédente."""
    avant = Counter(ident.split(":", 1)[0] for ident in precedent)
    return [
        f"{source} : {actuel.get(source, 0)} fiches contre {nombre} la fois précédente"
        for source, nombre in sorted(avant.items())
        if actuel.get(source, 0) < SEUIL_BAISSE * nombre
    ]


def lire_empreintes(chemin: Path) -> dict[str, str]:
    return json.loads(chemin.read_text(encoding="utf-8")) if chemin.exists() else {}


def ecarts(actuel: dict[str, str], precedent: dict[str, str]) -> tuple[list[str], list[str], list[str]]:
    ajoutees = sorted(actuel.keys() - precedent.keys())
    retirees = sorted(precedent.keys() - actuel.keys())
    modifiees = sorted(i for i in actuel.keys() & precedent.keys() if actuel[i] != precedent[i])
    return ajoutees, retirees, modifiees


def _liste(titre: str, elements: list[str], limite: int = 30) -> list[str]:
    if not elements:
        return []
    lignes = [f"\n### {titre} ({len(elements)})\n"]
    lignes += [f"- {e}" for e in elements[:limite]]
    if len(elements) > limite:
        lignes.append(f"- … et {len(elements) - limite} autres")
    return lignes


def markdown(rapport: Rapport, precedent: dict[str, str]) -> str:
    par_source = rapport.par_source()
    ajoutees, retirees, modifiees = ecarts(rapport.empreintes(), precedent)
    titres = {f.id: f.title_ar for f in rapport.fiches}
    sans_fr = [f.id for f in rapport.fiches if f.source != "dalil" and not f.title_fr]
    sans_pieces = [f"{f.id} — {f.title_ar}" for f in rapport.fiches if not f.sections_ar.documents]
    meme_titre = Counter((f.source, f.title_ar) for f in rapport.fiches)
    titres_doubles = [f"{source} — {titre} (×{n})" for (source, titre), n in sorted(meme_titre.items()) if n > 1]

    lignes = [
        "# Rapport de collecte",
        "",
        (
            f"Collecte du {rapport.date:%d/%m/%Y à %H:%M} UTC, {rapport.appels_reseau} appels réseau "
            "(les autres réponses viennent du cache local)."
        ),
        "",
        "| Source | Fiches |",
        "|---|---|",
        *(f"| {s} | {par_source.get(s, 0)} |" for s in ("dalil", "interieur", "manuel")),
        f"| **total** | **{len(rapport.fiches)}** |",
        "",
        (
            f"- Dalil : {rapport.dalil_annonces} fiches annoncées par la liste des ministères, "
            f"{rapport.dalil_doublons} doublons écartés, {len(rapport.dalil_rejets)} fiches refusées."
        ),
        f"- Alias : {rapport.alias}.",
        f"- Écarts avec la collecte précédente : {len(ajoutees)} ajoutées, {len(retirees)} retirées, "
        f"{len(modifiees)} modifiées."
        if precedent
        else "- Première collecte : pas de comparaison.",
    ]
    lignes += _liste("Fiches manuelles et notes en attente de relecture (non livrées)", rapport.a_relire)
    lignes += _liste("Alias écartés (fiche non livrée)", rapport.alias_ecartes)
    lignes += _liste("Fiches Dalil refusées", rapport.dalil_rejets)
    lignes += _liste("Fiches sans pièces à fournir", sans_pieces)
    lignes += _liste("Titres en double dans une même source", titres_doubles)
    lignes += _liste("Fiches de l'Intérieur ou manuelles sans titre français", sans_fr)
    if precedent:
        lignes += _liste("Fiches ajoutées", [f"{i} — {titres[i]}" for i in ajoutees])
        lignes += _liste("Fiches retirées", retirees)
        lignes += _liste("Fiches modifiées", [f"{i} — {titres[i]}" for i in modifiees])
    return "\n".join(lignes) + "\n"
