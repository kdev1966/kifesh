"""Fiches écrites à la main et notes de mise à jour (`seeder/fiches/*.yaml`, PRD § 7.3).

Deux formes de fichier :
- une **fiche** (`id`, `titre`, `sections`…) : une démarche absente des sources officielles en ligne ;
- une **note** (`note_pour`, `note`) : une mise à jour ajoutée à des fiches existantes (CIN à 15 ans, etc.).

Toute fiche ou note doit citer au moins une source officielle, sinon le seeder s'arrête. Une fiche ou note que
personne n'a encore relue (`relu_par`, `relu_le`) est mise de côté et signalée dans le rapport, jamais livrée.
"""

from __future__ import annotations

import datetime as dt
from dataclasses import dataclass, field
from pathlib import Path

import yaml

from kifesh_seeder.modele import AUDIENCES, Fiche, Sections

CHAMPS_SECTIONS = {"conditions", "documents", "etapes", "lieu", "delai", "frais", "textes_de_loi"}
CHAMPS_LISTES = {"conditions", "documents", "etapes", "textes_de_loi"}


class FicheInvalide(ValueError):
    pass


@dataclass
class Note:
    fichier: str
    pour: list[str]
    ar: str
    fr: str
    service_en_ligne: str = ""


@dataclass
class Manuelles:
    fiches: list[Fiche] = field(default_factory=list)
    notes: list[Note] = field(default_factory=list)
    a_relire: list[str] = field(default_factory=list)  # noms de fichiers


def _epoch(jour: object, fichier: str, cle: str) -> int:
    if not isinstance(jour, dt.date):
        raise FicheInvalide(f"{fichier} : {cle} doit être une date AAAA-MM-JJ")
    return int(dt.datetime(jour.year, jour.month, jour.day, tzinfo=dt.UTC).timestamp())


def _sources(doc: dict, fichier: str) -> list[str]:
    sources = doc.get("sources")
    if not isinstance(sources, list) or not sources:
        raise FicheInvalide(f"{fichier} : aucune source (au moins une source officielle est obligatoire)")
    urls = []
    for source in sources:
        url = str((source or {}).get("url") or "")
        if not url.startswith("https://"):
            raise FicheInvalide(f"{fichier} : source sans URL https ({source!r})")
        _epoch((source or {}).get("consulte_le"), fichier, "consulte_le")
        urls.append(url)
    return urls


def _sections(valeur: object, fichier: str) -> Sections:
    if not isinstance(valeur, dict):
        raise FicheInvalide(f"{fichier} : sections attendues sous forme de dictionnaire")
    inconnus = set(valeur) - CHAMPS_SECTIONS
    if inconnus:
        raise FicheInvalide(f"{fichier} : sections inconnues {sorted(inconnus)}")
    propres: dict[str, object] = {}
    for cle, contenu in valeur.items():
        if cle in CHAMPS_LISTES:
            if not isinstance(contenu, list):
                raise FicheInvalide(f"{fichier} : « {cle} » doit être une liste")
            propres[cle] = [" ".join(str(x).split()) for x in contenu if str(x).strip()]
        else:
            propres[cle] = " ".join(str(contenu or "").split())
    return Sections(**propres)  # type: ignore[arg-type]


def _texte_bilingue(valeur: object, fichier: str, cle: str) -> tuple[str, str]:
    if not isinstance(valeur, dict) or not str(valeur.get("ar") or "").strip():
        raise FicheInvalide(f"{fichier} : « {cle} » doit avoir au moins un texte arabe (ar)")
    return " ".join(str(valeur["ar"]).split()), " ".join(str(valeur.get("fr") or "").split())


def _avec_sources(texte: str, urls: list[str]) -> str:
    return texte + "\n" + "\n".join(urls) if texte else ""


def lire_fichier(chemin: Path, fetched_at: int) -> Fiche | Note:
    fichier = chemin.name
    doc = yaml.safe_load(chemin.read_text(encoding="utf-8"))
    if not isinstance(doc, dict):
        raise FicheInvalide(f"{fichier} : contenu YAML vide ou invalide")
    urls = _sources(doc, fichier)
    service = str(doc.get("service_en_ligne") or "")
    if service and not service.startswith("https://"):
        raise FicheInvalide(f"{fichier} : service_en_ligne doit être en https")

    if "note_pour" in doc:
        pour = doc["note_pour"]
        if not isinstance(pour, list) or not pour:
            raise FicheInvalide(f"{fichier} : note_pour doit lister des identifiants de fiches")
        ar, fr = _texte_bilingue(doc.get("note"), fichier, "note")
        return Note(fichier, [str(p) for p in pour], _avec_sources(ar, urls), _avec_sources(fr, urls), service)

    ident = str(doc.get("id") or "")
    if ident != chemin.stem:
        raise FicheInvalide(f"{fichier} : id « {ident} » différent du nom du fichier")
    titre_ar, titre_fr = _texte_bilingue(doc.get("titre"), fichier, "titre")
    sections = doc.get("sections") or {}
    audience = str(doc.get("audience") or "tous")
    if audience not in AUDIENCES:
        raise FicheInvalide(f"{fichier} : audience « {audience} » inconnue")
    ministere = doc.get("ministere") or {}
    fiche = Fiche(
        id=f"manuel:{ident}",
        source="manuel",
        source_url=urls[0],
        online_service_url=service,
        title_ar=titre_ar,
        title_fr=titre_fr,
        sections_ar=_sections(sections.get("ar"), fichier),
        sections_fr=_sections(sections["fr"], fichier) if sections.get("fr") else None,
        ministry_ar=str(ministere.get("ar") or ""),
        ministry_fr=str(ministere.get("fr") or ""),
        audience=audience,
        sources=urls,
        content_date=_epoch(doc.get("relu_le"), fichier, "relu_le") if doc.get("relu_le") else None,
        fetched_at=fetched_at,
    )
    try:
        fiche.verifier()
    except ValueError as erreur:
        raise FicheInvalide(str(erreur)) from erreur
    return fiche


def est_relue(chemin: Path) -> bool:
    doc = yaml.safe_load(chemin.read_text(encoding="utf-8")) or {}
    return bool(str(doc.get("relu_par") or "").strip()) and isinstance(doc.get("relu_le"), dt.date)


def charger(dossier: Path, fetched_at: int) -> Manuelles:
    manuelles = Manuelles()
    for chemin in sorted(dossier.glob("*.yaml")):
        element = lire_fichier(chemin, fetched_at)  # valide même ce qui attend sa relecture
        if not est_relue(chemin):
            manuelles.a_relire.append(chemin.name)
        elif isinstance(element, Note):
            manuelles.notes.append(element)
        else:
            manuelles.fiches.append(element)
    return manuelles


def appliquer_notes(fiches: list[Fiche], notes: list[Note]) -> None:
    par_id = {f.id: f for f in fiches}
    for note in notes:
        for ident in note.pour:
            fiche = par_id.get(ident)
            if fiche is None:
                raise FicheInvalide(f"{note.fichier} : la fiche {ident} n'existe pas")
            fiche.update_note_ar = "\n\n".join(t for t in (fiche.update_note_ar, note.ar) if t)
            fiche.update_note_fr = "\n\n".join(t for t in (fiche.update_note_fr, note.fr) if t)
            if note.service_en_ligne and not fiche.online_service_url:
                fiche.online_service_url = note.service_en_ligne
