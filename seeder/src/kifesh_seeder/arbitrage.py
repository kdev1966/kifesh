"""Arbitrage des cas ambigus par Gemma 3 1B (PRD § 5.2, point 5 ; étape 7) : mesuré avant d'entrer dans l'app.

L'app ne garde Gemma que s'il fait progresser le score (PRD § 8, § 12). Ce module rejoue donc l'arbitrage sur le jeu
d'évaluation, avec le même fichier GGUF, la même consigne et la même grammaire que l'app utiliserait :

1. `EvaluationTest` (app) écrit les candidates « mots + sens » de chaque question dans `rapports/candidats-sens.json` ;
2. pour chaque question non évidente qui a au moins deux candidates, Gemma reçoit la question et les candidates
   numérotées, et ne peut répondre qu'un numéro, `NONE` ou, si les candidates diffèrent par le cas, `CASE` ;
3. le score est recalculé de deux façons : Gemma **ouvre** la fiche choisie (ce que décrit le PRD), ou la **remonte**
   seulement en tête de la liste, sans l'ouvrir.

    kifesh-arbitrage           # écrit rapports/evaluation-gemma.md et .json
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
import sys
import time
from collections.abc import Callable
from dataclasses import dataclass, replace
from pathlib import Path

from kifesh_seeder import vecteurs
from kifesh_seeder.vecteurs import Modele

RACINE = Path(__file__).resolve().parents[2]  # seeder/
CANDIDATS = RACINE / "rapports" / "candidats-sens.json"
RAPPORT = RACINE / "rapports" / "evaluation-gemma"

# ggml-org/gemma-3-1b-it-qat-GGUF (licence Gemma), épinglé sur un commit : le Q4_0 QAT de Google, sans compte
# Hugging Face (le dépôt de Google exige d'accepter la licence, ce que l'app ne peut pas faire).
GEMMA = Modele(
    fichier="gemma-3-1b-it-qat-Q4_0.gguf",
    url="https://huggingface.co/ggml-org/gemma-3-1b-it-qat-GGUF/resolve/c2531de7eec944fecd05bb2c23804c50d5a915c4/"
    "gemma-3-1b-it-qat-Q4_0.gguf",
    taille=720_425_600,
    sha256="ef60e4e91a738c99ae9976b050657dfe68a4007a0ccca121b55ec0c413dccd58",
)

N_CTX = 2048
AUCUNE = "NONE"
CAS = "CASE"


@dataclass(frozen=True)
class Fiche:
    id: str
    titre_ar: str
    titre_fr: str | None
    ministere_ar: str | None


@dataclass(frozen=True)
class Issue:
    """Une question jouée : mêmes mesures que `EvaluationTest.Issue`."""

    numero: int
    q: str
    langue: str
    attendu: tuple[str, ...]
    ids: tuple[str, ...]
    evident: bool
    clarification: bool

    @property
    def premier(self) -> bool:
        return bool(self.ids) and self.ids[0] in self.attendu

    @property
    def dans_les_trois(self) -> bool:
        return any(i in self.attendu for i in self.ids[:3])

    @property
    def ouverture_juste(self) -> bool:
        return self.evident and self.premier

    @property
    def ouverture_fausse(self) -> bool:
        return self.evident and not self.premier


# --- Consigne et grammaire : les mêmes chaînes iront dans l'app si Gemma est gardé ---


def consigne(question: str, fiches: list[Fiche], cas_possible: bool) -> str:
    """Le tour « user » de Gemma 3 (pas de rôle système), puis l'ouverture du tour « model »."""
    lignes = []
    for n, f in enumerate(fiches, start=1):
        titre = f.titre_ar + (f" ({f.titre_fr})" if f.titre_fr else "")
        lignes.append(f"{n}. {titre}" + (f" — {f.ministere_ar}" if f.ministere_ar else ""))
    choix = ["the number of the procedure that answers the question", f"{AUCUNE} if none of them does"]
    if cas_possible:
        choix.append(f"{CAS} if the question does not say whether it is a first request, a renewal or a loss")
    texte = (
        "You help people in Tunisia find the right administrative procedure. "
        "The question may be in Tunisian Arabic (darija), Arabic or French.\n\n"
        f"Question: {question.strip()}\n\n"
        "Candidate procedures:\n" + "\n".join(lignes) + "\n\n"
        "Answer with " + ", or ".join(choix) + "."
    )
    return f"<start_of_turn>user\n{texte}<end_of_turn>\n<start_of_turn>model\n"


def grammaire(n: int, cas_possible: bool) -> str:
    """GBNF fermée : un numéro de 1 à n, NONE, ou CASE."""
    options = [f'"{i}"' for i in range(1, n + 1)] + [f'"{AUCUNE}"'] + ([f'"{CAS}"'] if cas_possible else [])
    return "root ::= " + " | ".join(options) + "\n"


def lire(reponse: str, ids: list[str]) -> tuple[str, str | None]:
    """("fiche", id), ("aucune", None) ou ("cas", None). Une sortie hors grammaire est une erreur."""
    r = reponse.strip()
    if r == AUCUNE:
        return "aucune", None
    if r == CAS:
        return "cas", None
    if r.isdigit() and 1 <= int(r) <= len(ids):
        return "fiche", ids[int(r) - 1]
    raise ValueError(f"réponse hors grammaire : {reponse!r}")


def appliquer(issue: Issue, decision: tuple[str, str | None], ouvrir: bool) -> Issue:
    """L'issue après l'arbitrage : la fiche choisie passe en tête (et s'ouvre si `ouvrir`)."""
    genre, choisie = decision
    if genre == "fiche":
        ids = (choisie, *[i for i in issue.ids if i != choisie])
        return replace(issue, ids=ids, evident=ouvrir, clarification=issue.clarification and not ouvrir)
    if genre == "cas":
        return replace(issue, clarification=True)
    return issue


def a_arbitrer(issue: Issue) -> bool:
    return not issue.evident and len(issue.ids) >= 2


# --- Score ---


def taux(issues: list[Issue], mesure: Callable[[Issue], bool]) -> float:
    return sum(map(mesure, issues)) / len(issues) if issues else 0.0


def resume(issues: list[Issue]) -> dict:
    avec = [i for i in issues if i.attendu]
    hors = [i for i in issues if not i.attendu]
    return {
        "questions": len(avec),
        "hors_sujet": len(hors),
        "premiere_place": round(taux(avec, lambda i: i.premier), 4),
        "trois_premieres": round(taux(avec, lambda i: i.dans_les_trois), 4),
        "aucune_reponse": round(taux(avec, lambda i: not i.ids), 4),
        "ouverture_juste": round(taux(avec, lambda i: i.ouverture_juste), 4),
        "ouverture_fausse": round(taux(avec, lambda i: i.ouverture_fausse), 4),
        "clarification": round(taux(avec, lambda i: i.clarification), 4),
        "hors_sujet_ouverts": sum(i.evident for i in hors),
    }


# --- Lecture des entrées ---


def charger_issues(chemin: Path = CANDIDATS) -> tuple[str, list[Issue], dict[int, bool]]:
    """Les issues « mots + sens », et pour chaque question si les candidates diffèrent par le cas."""
    d = json.loads(chemin.read_text(encoding="utf-8"))
    issues = [
        Issue(
            numero=o["numero"],
            q=o["q"],
            langue=o["langue"],
            attendu=tuple(o["attendu"]),
            ids=tuple(o["candidats"]),
            evident=o["evident"],
            clarification=o["lieu_a_preciser"] or bool(o["cas_a_preciser"]),
        )
        for o in d["questions"]
    ]
    cas = {o["numero"]: bool(o["cas_a_preciser"]) for o in d["questions"]}
    return d["seed_date"], issues, cas


def charger_fiches(base: Path, ids: set[str]) -> dict[str, Fiche]:
    c = sqlite3.connect(base)
    try:
        marques = ",".join("?" * len(ids))
        lignes = c.execute(
            f"SELECT id, title_ar, title_fr, ministry_ar FROM procedures WHERE id IN ({marques})", sorted(ids)
        ).fetchall()
    finally:
        c.close()
    return {i: Fiche(i, ar, fr, mi) for i, ar, fr, mi in lignes}


# --- Modèle ---


class Arbitre:
    """Gemma 3 1B par llama-cpp-python, décodage glouton sous grammaire (comme l'app : température 0)."""

    def __init__(self, chemin: Path):
        from llama_cpp import Llama, LlamaGrammar  # extra « vecteurs »

        self._grammaire = LlamaGrammar
        self._llm = Llama(model_path=str(chemin), n_ctx=N_CTX, n_gpu_layers=0, verbose=False, seed=0)

    def repondre(self, invite: str, regles: str) -> str:
        sortie = self._llm.create_completion(
            invite, max_tokens=4, temperature=0.0, grammar=self._grammaire.from_string(regles, verbose=False)
        )
        return sortie["choices"][0]["text"]


class Cache:
    """Réponses gardées par empreinte (modèle, consigne, grammaire) : relancer ne rejoue que ce qui a changé."""

    def __init__(self, chemin: Path):
        self.chemin = chemin
        self.donnees: dict[str, str] = json.loads(chemin.read_text()) if chemin.is_file() else {}

    def reponse(self, invite: str, regles: str, calculer: Callable[[str, str], str]) -> str:
        cle = hashlib.sha256(f"{GEMMA.sha256}\n{invite}\n{regles}".encode()).hexdigest()
        if cle not in self.donnees:
            self.donnees[cle] = calculer(invite, regles)
        return self.donnees[cle]

    def ecrire(self) -> None:
        self.chemin.parent.mkdir(parents=True, exist_ok=True)
        self.chemin.write_text(json.dumps(self.donnees, indent=0, sort_keys=True))


def arbitrer(
    issues: list[Issue], cas: dict[int, bool], fiches: dict[str, Fiche], repondre: Callable[[str, str], str]
) -> dict[int, tuple[str, str | None]]:
    decisions = {}
    for issue in filter(a_arbitrer, issues):
        possible = cas[issue.numero]
        invite = consigne(issue.q, [fiches[i] for i in issue.ids], possible)
        decisions[issue.numero] = lire(repondre(invite, grammaire(len(issue.ids), possible)), list(issue.ids))
    return decisions


# --- Rapport ---


def _pc(x: float) -> str:
    return f"{100 * x:.0f} %"


def markdown(seed: str, scores: dict[str, dict], decisions: dict, issues: list[Issue], fiches, duree: float) -> str:
    entetes = [
        ("premiere_place", "1re place"),
        ("trois_premieres", "3 premières"),
        ("ouverture_juste", "Ouverture juste"),
        ("ouverture_fausse", "Ouverture fausse"),
        ("clarification", "Clarification"),
    ]
    noms = {"sens": "mots + sens (sans Gemma)", "remonte": "Gemma remonte son choix", "ouvre": "Gemma ouvre son choix"}
    out = [
        "# Évaluation : arbitrage par Gemma 3 1B",
        "",
        (
            f"Base du {seed}. Produit par `kifesh-arbitrage` (seeder) à partir des candidates de `EvaluationTest`. "
            "**Jeu non relu par un locuteur tunisien : score provisoire.**"
        ),
        f"{len(decisions)} questions arbitrées (non évidentes, au moins deux candidates), "
        + (
            f"{duree / max(len(decisions), 1):.1f} s par question sur l'ordinateur (CPU)."
            if duree
            else "réponses relues du cache (out/cache/arbitrage.json)."
        ),
        "",
        "| Mode | " + " | ".join(t for _, t in entetes) + " | Hors sujet ouverts |",
        "|---|" + "---|" * (len(entetes) + 1),
    ]
    for mode, s in scores.items():
        out.append(
            f"| {noms[mode]} | " + " | ".join(_pc(s[k]) for k, _ in entetes) + f" | {s['hors_sujet_ouverts']} |"
        )
    compte = {g: sum(1 for d in decisions.values() if d[0] == g) for g in ("fiche", "aucune", "cas")}
    out += ["", f"Réponses de Gemma : {compte['fiche']} fiches, {compte['aucune']} « aucune », {compte['cas']} « cas ».", ""]
    par_numero = {i.numero: i for i in issues}

    def titre(i: str) -> str:
        f = fiches.get(i)
        return (f.titre_fr or f.titre_ar) if f else i

    gagnees = [n for n, d in decisions.items() if d[0] == "fiche" and d[1] in par_numero[n].attendu and not par_numero[n].premier]
    perdues = [n for n, d in decisions.items() if d[0] == "fiche" and par_numero[n].premier and d[1] not in par_numero[n].attendu]
    hors = [n for n, d in decisions.items() if d[0] == "fiche" and not par_numero[n].attendu]
    for titre_section, numeros in (
        ("Bonne fiche remontée en tête par Gemma", gagnees),
        ("Bonne fiche déjà en tête, déplacée par Gemma", perdues),
        ("Question hors sujet : Gemma choisit quand même une fiche", hors),
    ):
        out += [f"## {titre_section} ({len(numeros)})", ""]
        for n in sorted(numeros):
            i = par_numero[n]
            out.append(f"- q{n} [{i.langue}] « {i.q} » → {titre(decisions[n][1])}")
        out.append("")
    return "\n".join(out)


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--base", type=Path, default=RACINE / "out" / "kifesh.db")
    p.add_argument("--candidats", type=Path, default=CANDIDATS)
    p.add_argument("--modeles", type=Path, default=RACINE / "out" / "modeles")
    p.add_argument("--cache", type=Path, default=RACINE / "out" / "cache" / "arbitrage.json")
    a = p.parse_args(argv)

    seed, issues, cas = charger_issues(a.candidats)
    fiches = charger_fiches(a.base, {i for x in issues for i in x.ids} | {i for x in issues for i in x.attendu})
    arbitre: Arbitre | None = None

    def repondre(invite: str, regles: str) -> str:
        nonlocal arbitre
        arbitre = arbitre or Arbitre(vecteurs.obtenir_modele(a.modeles, GEMMA))
        return arbitre.repondre(invite, regles)

    cache = Cache(a.cache)
    debut = time.monotonic()
    try:
        decisions = arbitrer(issues, cas, fiches, lambda i, r: cache.reponse(i, r, repondre))
    finally:
        cache.ecrire()
    duree = time.monotonic() - debut if arbitre else 0.0

    def apres(ouvrir: bool) -> list[Issue]:
        return [appliquer(i, decisions[i.numero], ouvrir) if i.numero in decisions else i for i in issues]

    scores = {"sens": resume(issues), "remonte": resume(apres(False)), "ouvre": resume(apres(True))}
    RAPPORT.with_suffix(".json").write_text(
        json.dumps({"seed_date": seed, "modele": GEMMA.identifiant, "jeu_relu": False, **scores}, indent=1) + "\n"
    )
    texte = markdown(seed, scores, decisions, issues, fiches, duree)
    RAPPORT.with_suffix(".md").write_text(texte + "\n", encoding="utf-8")
    print("\n".join(texte.splitlines()[:14]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
