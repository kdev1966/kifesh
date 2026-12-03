"""Vecteurs de sens des fiches (PRD § 4, point 6) : EmbeddingGemma 2, le même fichier GGUF que le téléphone.

Chaque fiche est présentée avec la consigne de document d'EmbeddingGemma (« title: … | text: … »), la question avec
la consigne de requête : les mêmes chaînes que `Consignes.kt` dans l'app, sinon les vecteurs ne se comparent plus.
Les vecteurs sont gardés en entier (768 flottants normalisés) dans un cache local, rangé par empreinte du modèle et
du texte : relancer ne recalcule que les fiches qui ont changé. La base reçoit les [DIMENSION] premières valeurs,
renormalisées (EmbeddingGemma est entraîné pour qu'on puisse couper ses vecteurs).

    kifesh-vecteurs            # remplit la table embeddings de out/kifesh.db
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import math
import sqlite3
import ssl
import struct
import sys
import urllib.request
from collections.abc import Callable, Iterable
from dataclasses import dataclass
from pathlib import Path

import certifi

RACINE = Path(__file__).resolve().parents[2]  # seeder/


@dataclass(frozen=True)
class Modele:
    fichier: str
    url: str
    taille: int
    sha256: str

    @property
    def identifiant(self) -> str:
        """Écrit dans `embeddings.model` : l'app recalcule les vecteurs d'un autre modèle (PRD § 7.2)."""
        return f"{self.fichier}@{self.sha256}"


# unsloth/embeddinggemma-2-GGUF, partie texte Q8_0 (Apache 2.0), épinglé sur un commit : le même fichier que l'app.
EMBEDDINGGEMMA = Modele(
    fichier="embeddinggemma-2-Q8_0.gguf",
    url="https://huggingface.co/unsloth/embeddinggemma-2-GGUF/resolve/031f0d4b35536f69ab3509d4893c923264fcf253/"
    "embeddinggemma-2-Q8_0.gguf",
    taille=309_855_520,
    sha256="6f1bd4ac6c5df7444f9cca7ca36cafe6cfa34cd6f49fefb1e0b4be8143aed8bc",
)

N_CTX = 512  # comme EmbeddingService.N_CTX dans l'app
DIMENSION_COMPLETE = 768
DIMENSION = 256  # dimension livrée : autant que 768 sur le jeu d’évaluation (03/12/2026), base 3 fois plus légère
DOCUMENTS_MAX = 5  # « pièces principales » : les premières pièces à fournir


class ErreurModele(RuntimeError):
    pass


class TexteTropLong(ErreurModele):
    pass


# --- Consignes : mêmes chaînes que app/.../llm/Consignes.kt ---


def consigne_fiche(titre: str, texte: str) -> str:
    return f"title: {titre.strip() or 'none'} | text: {texte.strip()}"


def consigne_question(texte: str) -> str:
    return f"task: search result | query: {texte.strip()}"


def texte_fiche(
    title_ar: str, title_fr: str | None, ministry_ar: str | None, documents: Iterable[str], pieces: int = DOCUMENTS_MAX
) -> tuple[str, str]:
    """Titre et texte présentés au modèle : titre arabe ; titre français, ministère, premières [pieces] pièces."""
    morceaux = [title_fr or "", ministry_ar or "", *list(documents)[:pieces]]
    return title_ar, " ; ".join(m.strip() for m in morceaux if m and m.strip())


# --- Vecteurs ---


def normaliser(vecteur: list[float]) -> list[float]:
    norme = math.sqrt(sum(v * v for v in vecteur))
    if norme == 0:
        raise ErreurModele("vecteur nul")
    return [v / norme for v in vecteur]


def couper(vecteur: list[float], dimension: int) -> list[float]:
    """Les [dimension] premières valeurs, renormalisées (Matryoshka)."""
    return normaliser(vecteur[:dimension])


def en_octets(vecteur: list[float]) -> bytes:
    """Flottants 32 bits petit-boutistes, comme les lit l'app."""
    return struct.pack(f"<{len(vecteur)}f", *vecteur)


def depuis_octets(octets: bytes) -> list[float]:
    return list(struct.unpack(f"<{len(octets) // 4}f", octets))


def en_base64(vecteur: list[float]) -> str:
    return base64.b64encode(en_octets(vecteur)).decode("ascii")


class Vectoriseur:
    """EmbeddingGemma par llama-cpp-python, comme `nativeEmbed` de l'app : tokens avec les jetons spéciaux, un seul
    passage, vecteur regroupé (pooling du GGUF) de `n_embd_out` valeurs, normalisé. `Llama.embed` ne convient pas :
    il lit `n_embd` valeurs (512, la taille interne) au lieu des 768 de sortie d'EmbeddingGemma 2. Le texte doit tenir
    dans [N_CTX] tokens : rien n'est coupé en silence."""

    def __init__(self, chemin: Path):
        try:
            import llama_cpp
            from llama_cpp import Llama
        except ImportError as erreur:  # dépendance facultative : pip install -e '.[vecteurs]'
            raise ErreurModele("llama-cpp-python absent : pip install -e '.[vecteurs]'") from erreur
        self._api = llama_cpp
        self._llm = Llama(
            model_path=str(chemin), embedding=True, n_ctx=N_CTX, n_batch=N_CTX, n_ubatch=N_CTX, verbose=False
        )
        self._dimension = llama_cpp.llama_model_n_embd_out(self._llm._model.model)
        if self._dimension != DIMENSION_COMPLETE:
            raise ErreurModele(f"dimension {self._dimension}, {DIMENSION_COMPLETE} attendue")

    def tokens(self, texte: str) -> list[int]:
        return self._llm.tokenize(texte.encode("utf-8"), add_bos=True, special=False)

    def __call__(self, texte: str) -> list[float]:
        tokens = self.tokens(texte)
        if len(tokens) > N_CTX:
            raise TexteTropLong(f"texte trop long pour {N_CTX} tokens : {texte[:80]}…")
        api, ctx, lot = self._api, self._llm._ctx.ctx, self._llm._batch
        lot.reset()
        lot.add_sequence(tokens, 0, True)
        api.llama_memory_clear(api.llama_get_memory(ctx), True)
        if api.llama_decode(ctx, lot.batch) < 0:
            raise ErreurModele("décodage impossible")
        sortie = api.llama_get_embeddings_seq(ctx, 0)
        if not sortie:
            raise ErreurModele("vecteur absent")
        return normaliser([float(sortie[i]) for i in range(self._dimension)])


class Cache:
    """Vecteurs complets déjà calculés, par (empreinte du modèle, empreinte du texte présenté)."""

    def __init__(self, chemin: Path, modele: Modele):
        chemin.parent.mkdir(parents=True, exist_ok=True)
        self._connexion = sqlite3.connect(chemin)
        self._connexion.execute(
            "CREATE TABLE IF NOT EXISTS vecteurs (modele TEXT, texte TEXT, vecteur BLOB, PRIMARY KEY (modele, texte))"
        )
        self._modele = modele.sha256
        self.calcules = 0

    def vecteur(self, texte: str, calculer: Callable[[str], list[float]]) -> list[float]:
        cle = hashlib.sha256(texte.encode("utf-8")).hexdigest()
        ligne = self._connexion.execute(
            "SELECT vecteur FROM vecteurs WHERE modele = ? AND texte = ?", (self._modele, cle)
        ).fetchone()
        if ligne:
            return depuis_octets(ligne[0])
        vecteur = calculer(texte)
        self._connexion.execute("INSERT INTO vecteurs VALUES (?,?,?)", (self._modele, cle, en_octets(vecteur)))
        self._connexion.commit()
        self.calcules += 1
        return vecteur

    def fermer(self) -> None:
        self._connexion.close()


def empreinte(chemin: Path) -> str:
    h = hashlib.sha256()
    with chemin.open("rb") as f:
        while bloc := f.read(1 << 20):
            h.update(bloc)
    return h.hexdigest()


def obtenir_modele(dossier: Path, modele: Modele = EMBEDDINGGEMMA) -> Path:
    """Le fichier du modèle, téléchargé depuis Hugging Face s'il manque (reprise d'un « .partiel »), puis vérifié."""
    final = dossier / modele.fichier
    if not final.is_file():
        dossier.mkdir(parents=True, exist_ok=True)
        partiel = final.with_name(final.name + ".partiel")
        deja = partiel.stat().st_size if partiel.is_file() else 0
        requete = urllib.request.Request(modele.url, headers={"User-Agent": "kifesh-seeder"})
        if deja:
            requete.add_header("Range", f"bytes={deja}-")
        contexte = ssl.create_default_context(cafile=certifi.where())
        print(f"téléchargement de {modele.fichier} ({modele.taille / 1e6:.0f} Mo)…", file=sys.stderr)
        with urllib.request.urlopen(requete, context=contexte, timeout=60) as reponse:
            mode = "ab" if deja and reponse.status == 206 else "wb"
            with partiel.open(mode) as f:
                while bloc := reponse.read(1 << 20):
                    f.write(bloc)
        partiel.replace(final)
    if final.stat().st_size != modele.taille or empreinte(final) != modele.sha256:
        raise ErreurModele(f"{final} : taille ou empreinte inattendue (supprimer le fichier et relancer)")
    return final


def remplir(base: Path, calculer: Callable[[str], list[float]], cache: Cache, modele: Modele = EMBEDDINGGEMMA) -> int:
    """Calcule le vecteur de chaque fiche et remplace le contenu de la table `embeddings`."""
    connexion = sqlite3.connect(base)
    try:
        lignes = connexion.execute(
            "SELECT id, title_ar, title_fr, ministry_ar, sections_ar FROM procedures ORDER BY id"
        ).fetchall()
        vecteurs = []
        for numero, (fiche_id, title_ar, title_fr, ministry_ar, sections_ar) in enumerate(lignes, start=1):
            documents = json.loads(sections_ar).get("documents", [])
            # Une fiche dont les premières pièces dépassent le contexte en garde moins (toujours de la même façon).
            for pieces in range(DOCUMENTS_MAX, -1, -1):
                titre, texte = texte_fiche(title_ar, title_fr, ministry_ar, documents, pieces)
                try:
                    vecteur = cache.vecteur(consigne_fiche(titre, texte), calculer)
                    break
                except TexteTropLong:
                    if pieces == 0:
                        raise
            vecteurs.append((fiche_id, modele.identifiant, DIMENSION, en_octets(couper(vecteur, DIMENSION))))
            if numero % 250 == 0:
                print(f"  {numero}/{len(lignes)} fiches", file=sys.stderr)
        connexion.execute("DELETE FROM embeddings")
        connexion.executemany("INSERT INTO embeddings VALUES (?,?,?,?)", vecteurs)
        connexion.execute("INSERT OR REPLACE INTO meta VALUES ('embeddings_model', ?)", (modele.identifiant,))
        connexion.commit()
        connexion.execute("VACUUM")
    finally:
        connexion.close()
    return len(vecteurs)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="kifesh-vecteurs", description=__doc__)
    parser.add_argument("--base", type=Path, default=RACINE / "out" / "kifesh.db")
    parser.add_argument("--modeles", type=Path, default=RACINE / "out" / "modeles")
    parser.add_argument("--cache", type=Path, default=RACINE / "out" / "cache" / "vecteurs.sqlite")
    args = parser.parse_args(argv)
    try:
        chemin = obtenir_modele(args.modeles)
        cache = Cache(args.cache, EMBEDDINGGEMMA)
        try:
            n = remplir(args.base, Vectoriseur(chemin), cache)
        finally:
            cache.fermer()
    except ErreurModele as erreur:
        print(f"ÉCHEC : {erreur}", file=sys.stderr)
        return 1
    print(f"{n} vecteurs ({DIMENSION} dimensions) écrits dans {args.base}, dont {cache.calcules} calculés")
    return 0


if __name__ == "__main__":
    sys.exit(main())
