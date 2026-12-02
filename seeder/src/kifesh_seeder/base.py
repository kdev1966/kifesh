"""Écriture de `kifesh.db` (PRD § 7.1). La table `embeddings` est créée vide : les vecteurs arrivent à l'étape 4."""

from __future__ import annotations

import json
import sqlite3
from pathlib import Path

from kifesh_seeder.alias import Alias
from kifesh_seeder.modele import Fiche
from kifesh_seeder.normalisation import texte_fts

DB_VERSION = 1
NORMALISATION_VERSION = 1  # à incrémenter si texte_fts ou la normalisation change (l'app réindexe alors)

SCHEMA = """
CREATE TABLE procedures (
    id TEXT PRIMARY KEY,
    source TEXT NOT NULL CHECK (source IN ('dalil', 'interieur', 'manuel')),
    source_url TEXT NOT NULL,
    sources TEXT NOT NULL,
    online_service_url TEXT,
    title_ar TEXT NOT NULL,
    title_fr TEXT,
    ministry_ar TEXT,
    ministry_fr TEXT,
    structure_ar TEXT,
    audience TEXT NOT NULL CHECK (audience IN ('tunisie', 'etranger', 'tous')),
    sections_ar TEXT NOT NULL,
    sections_fr TEXT,
    fee_amount REAL,
    update_note_ar TEXT,
    update_note_fr TEXT,
    content_date INTEGER,
    fetched_at INTEGER NOT NULL,
    content_hash TEXT NOT NULL,
    is_preseeded INTEGER NOT NULL
);
CREATE TABLE procedure_aliases (
    id INTEGER PRIMARY KEY,
    procedure_id TEXT NOT NULL REFERENCES procedures(id) ON DELETE CASCADE,
    alias_text TEXT NOT NULL,
    alias_norm TEXT NOT NULL,
    lang TEXT NOT NULL CHECK (lang IN ('darija', 'ar', 'fr', 'arabizi'))
);
CREATE INDEX procedure_aliases_norm ON procedure_aliases(alias_norm);
CREATE VIRTUAL TABLE procedures_fts USING fts4(procedure_id, text_norm, notindexed=procedure_id, tokenize=simple);
CREATE TABLE embeddings (
    procedure_id TEXT PRIMARY KEY REFERENCES procedures(id) ON DELETE CASCADE,
    model TEXT NOT NULL,
    dim INTEGER NOT NULL,
    vector BLOB NOT NULL
);
CREATE TABLE pending_queries (
    id INTEGER PRIMARY KEY,
    query_text TEXT NOT NULL,
    query_norm TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    status TEXT NOT NULL
);
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
"""


def texte_indexe(fiche: Fiche, alias: list[Alias]) -> str:
    """Titres + alias + pièces à fournir (PRD § 5.2), normalisés pour FTS."""
    morceaux = [fiche.title_ar, fiche.title_fr, *(a.texte for a in alias), *fiche.sections_ar.documents]
    if fiche.sections_fr:
        morceaux += fiche.sections_fr.documents
    return texte_fts(" ".join(m for m in morceaux if m))


def ecrire(chemin: Path, fiches: list[Fiche], alias: list[Alias], meta: dict[str, str]) -> None:
    """Écrit la base dans un fichier temporaire puis le renomme : jamais de base à moitié écrite."""
    chemin.parent.mkdir(parents=True, exist_ok=True)
    provisoire = chemin.with_suffix(".tmp")
    provisoire.unlink(missing_ok=True)

    ids = {f.id for f in fiches}
    orphelins = sorted({a.procedure_id for a in alias} - ids)
    if orphelins:
        raise ValueError(f"alias pour des fiches absentes : {', '.join(orphelins)}")
    alias_par_fiche: dict[str, list[Alias]] = {}
    for a in alias:
        alias_par_fiche.setdefault(a.procedure_id, []).append(a)

    connexion = sqlite3.connect(provisoire)
    try:
        connexion.executescript(SCHEMA)
        connexion.executemany(
            "INSERT INTO procedures VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            [
                (
                    f.id,
                    f.source,
                    f.source_url,
                    json.dumps(f.sources),
                    f.online_service_url or None,
                    f.title_ar,
                    f.title_fr or None,
                    f.ministry_ar or None,
                    f.ministry_fr or None,
                    f.structure_ar or None,
                    f.audience,
                    f.sections_ar.en_json(),
                    f.sections_fr.en_json() if f.sections_fr else None,
                    f.fee_amount,
                    f.update_note_ar or None,
                    f.update_note_fr or None,
                    f.content_date,
                    f.fetched_at,
                    f.content_hash(),
                    int(f.is_preseeded),
                )
                for f in fiches
            ],
        )
        connexion.executemany(
            "INSERT INTO procedure_aliases (procedure_id, alias_text, alias_norm, lang) VALUES (?,?,?,?)",
            [(a.procedure_id, a.texte, a.norm, a.lang) for a in alias],
        )
        connexion.executemany(
            "INSERT INTO procedures_fts (procedure_id, text_norm) VALUES (?,?)",
            [(f.id, texte_indexe(f, alias_par_fiche.get(f.id, []))) for f in fiches],
        )
        tout_meta = {"db_version": str(DB_VERSION), "normalisation_version": str(NORMALISATION_VERSION), **meta}
        connexion.executemany("INSERT INTO meta VALUES (?,?)", sorted(tout_meta.items()))
        connexion.execute(f"PRAGMA user_version = {DB_VERSION}")
        connexion.commit()
        connexion.execute("VACUUM")
    finally:
        connexion.close()
    provisoire.replace(chemin)
