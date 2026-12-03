"""Jeu d'évaluation de la recherche (`seeder/evaluation.yaml`, PRD § 8) : vérification et export pour l'app.

La recherche « mots seuls » est celle de l'app (Kotlin) : c'est elle qui joue le jeu, dans un test JVM sur la vraie
`kifesh.db` (`EvaluationTest`), et écrit le score dans `seeder/rapports/evaluation-mots.md`. Le seeder vérifie le jeu,
passe les questions en darija aux marqueurs de darija-core et l'exporte en JSON.

    kifesh-evaluation              # vérifie (fiches présentes dans out/kifesh.db) et réécrit l'export
    kifesh-evaluation --vecteurs   # en plus, vecteurs EmbeddingGemma des questions (mode « mots + sens »)
"""

from __future__ import annotations

import argparse
import json
import sqlite3
import sys
from collections import Counter
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

import yaml
from darija import markers, script_ratio

from kifesh_seeder import vecteurs

RACINE = Path(__file__).resolve().parents[2]  # seeder/
SOURCE = RACINE / "evaluation.yaml"
EXPORT = RACINE.parent / "app" / "src" / "test" / "resources" / "evaluation" / "questions.json"
EXPORT_VECTEURS = EXPORT.with_name("vecteurs-questions.json")
RAPPORT = RACINE / "rapports" / "evaluation-questions.md"

LANGUES = ("darija", "ar", "fr", "arabizi", "voix")
LIEUX = ("tunisie", "etranger")
MINIMUM = 100


class JeuInvalide(ValueError):
    pass


@dataclass(frozen=True)
class Question:
    numero: int
    q: str
    langue: str
    lieu: str
    attendu: tuple[str, ...]


@dataclass(frozen=True)
class Jeu:
    questions: list[Question]
    relu_par: str
    relu_le: str


def charger(chemin: Path = SOURCE) -> Jeu:
    doc = yaml.safe_load(chemin.read_text(encoding="utf-8")) or {}
    brutes = doc.get("questions")
    if not isinstance(brutes, list):
        raise JeuInvalide(f"{chemin.name} : liste « questions » absente")
    questions = []
    vues: set[str] = set()
    for numero, brute in enumerate(brutes, start=1):
        if not isinstance(brute, dict):
            raise JeuInvalide(f"question {numero} : un dictionnaire est attendu")
        q = " ".join(str(brute.get("q") or "").split())
        langue = brute.get("langue")
        lieu = brute.get("lieu") or "tunisie"
        attendu = brute.get("attendu")
        if not q:
            raise JeuInvalide(f"question {numero} : texte vide")
        if q in vues:
            raise JeuInvalide(f"question {numero} : « {q} » est en double")
        if langue not in LANGUES:
            raise JeuInvalide(f"question {numero} : langue « {langue} » inconnue ({', '.join(LANGUES)})")
        if lieu not in LIEUX:
            raise JeuInvalide(f"question {numero} : lieu « {lieu} » inconnu ({', '.join(LIEUX)})")
        if not isinstance(attendu, list):
            raise JeuInvalide(f"question {numero} : « attendu » doit être une liste (vide = hors sujet)")
        vues.add(q)
        questions.append(Question(numero, q, langue, lieu, tuple(str(a) for a in attendu)))
    if len(questions) < MINIMUM:
        raise JeuInvalide(f"{len(questions)} questions : il en faut au moins {MINIMUM} (PRD § 8)")
    return Jeu(questions, str(doc.get("relu_par") or "").strip(), str(doc.get("relu_le") or "").strip())


def verifier_fiches(jeu: Jeu, base: Path) -> None:
    """Toute fiche attendue doit exister dans la base produite par le seeder."""
    connexion = sqlite3.connect(f"file:{base}?mode=ro", uri=True)
    try:
        ids = {ligne[0] for ligne in connexion.execute("SELECT id FROM procedures")}
    finally:
        connexion.close()
    absentes = sorted({(q.numero, a) for q in jeu.questions for a in q.attendu if a not in ids})
    if absentes:
        raise JeuInvalide("fiches attendues absentes de la base : " + ", ".join(f"q{n} {a}" for n, a in absentes))


def _en_lettres_arabes(texte: str) -> bool:
    ratio = script_ratio(texte)
    return ratio.get("arabic", 0.0) > ratio.get("latin", 0.0)


def sans_marqueur(jeu: Jeu) -> list[Question]:
    """Questions en darija (ou voix en lettres arabes) où darija-core ne trouve aucun marqueur tunisien."""
    return [
        q
        for q in jeu.questions
        if (q.langue == "darija" or (q.langue == "voix" and _en_lettres_arabes(q.q))) and not markers.find(q.q)
    ]


def contenu_export(jeu: Jeu) -> str:
    lignes = [
        {"numero": q.numero, "q": q.q, "langue": q.langue, "lieu": q.lieu, "attendu": list(q.attendu)}
        for q in jeu.questions
    ]
    return (
        json.dumps({"relu": bool(jeu.relu_par and jeu.relu_le), "questions": lignes}, ensure_ascii=False, indent=1)
        + "\n"
    )


def contenu_vecteurs(jeu: Jeu, calculer: Callable[[str], list[float]], modele: vecteurs.Modele) -> str:
    """Vecteur complet (768) de chaque question, avec la consigne de requête, en base64 (float32 petit-boutiste)."""
    lignes = {q.q: vecteurs.en_base64(calculer(vecteurs.consigne_question(q.q))) for q in jeu.questions}
    return json.dumps({"modele": modele.identifiant, "vecteurs": lignes}, ensure_ascii=False, indent=0) + "\n"


def rapport(jeu: Jeu) -> str:
    par_langue = Counter(q.langue for q in jeu.questions)
    hors_sujet = sum(1 for q in jeu.questions if not q.attendu)
    a_l_etranger = sum(1 for q in jeu.questions if q.lieu == "etranger")
    relu = (
        f"relu par {jeu.relu_par} le {jeu.relu_le}"
        if jeu.relu_par and jeu.relu_le
        else "**non relu** (scores provisoires)"
    )
    lignes = [
        "# Jeu d'évaluation : questions",
        "",
        f"{len(jeu.questions)} questions, {relu}. {hors_sujet} hors sujet, {a_l_etranger} posées depuis l'étranger.",
        "",
        "| Langue | Questions |",
        "|---|---|",
        *(f"| {langue} | {par_langue.get(langue, 0)} |" for langue in LANGUES),
        "",
        "## Questions en darija sans marqueur tunisien (darija-core)",
        "",
        "À relire : soit la question est en arabe standard (changer sa langue), soit le dialecte n'y est pas marqué.",
        "",
    ]
    lignes += [f"- q{q.numero} : {q.q}" for q in sans_marqueur(jeu)] or ["- aucune"]
    return "\n".join(lignes) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="kifesh-evaluation", description=__doc__)
    parser.add_argument("--base", type=Path, default=RACINE / "out" / "kifesh.db")
    parser.add_argument("--vecteurs", action="store_true", help="calculer aussi les vecteurs des questions")
    parser.add_argument("--modeles", type=Path, default=RACINE / "out" / "modeles")
    parser.add_argument("--cache", type=Path, default=RACINE / "out" / "cache" / "vecteurs.sqlite")
    args = parser.parse_args(argv)
    try:
        jeu = charger()
        verifier_fiches(jeu, args.base)
    except JeuInvalide as erreur:
        print(f"ÉCHEC : {erreur}", file=sys.stderr)
        return 1
    EXPORT.parent.mkdir(parents=True, exist_ok=True)
    EXPORT.write_text(contenu_export(jeu), encoding="utf-8")
    RAPPORT.write_text(rapport(jeu), encoding="utf-8")
    print(f"{len(jeu.questions)} questions vérifiées → {EXPORT}")
    print(f"rapport : {RAPPORT} ({len(sans_marqueur(jeu))} questions en darija sans marqueur)")
    if args.vecteurs:
        try:
            cache = vecteurs.Cache(args.cache, vecteurs.EMBEDDINGGEMMA)
            try:
                calculer = vecteurs.Vectoriseur(vecteurs.obtenir_modele(args.modeles))
                contenu = contenu_vecteurs(jeu, lambda t: cache.vecteur(t, calculer), vecteurs.EMBEDDINGGEMMA)
            finally:
                cache.fermer()
        except vecteurs.ErreurModele as erreur:
            print(f"ÉCHEC : {erreur}", file=sys.stderr)
            return 1
        EXPORT_VECTEURS.write_text(contenu, encoding="utf-8")
        print(f"vecteurs des questions → {EXPORT_VECTEURS}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
