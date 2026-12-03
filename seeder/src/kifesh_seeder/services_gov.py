"""Portail services.gov.tn : complément français des fiches Dalil, après relecture.

Le portail (WordPress, en français seulement) range ses fiches par ministère et par « événement de vie ». Chaque
fiche est un bloc repliable (`details.e-n-accordion-item`) : le titre dans `summary`, puis des champs
`h6.eael-feature-list-title` / `p.eael-feature-list-content` (Service, Conditions d'accès, Documents demandés,
Étapes…). Le même service revient sur plusieurs pages : on garde une fiche par titre.

Le portail recoupe surtout Dalil : il ne crée pas de fiche, il enrichit une fiche Dalil déjà livrée de son titre
français, du lien vers le service en ligne et de la page du portail parmi ses sources. Le rapprochement se fait en
deux temps, pour que rien n'entre dans la base sans relecture :

1. `kifesh-services-gov` lit le portail, compare chaque fiche aux fiches Dalil du même ministère (vecteurs
   EmbeddingGemma de `out/kifesh.db`) et écrit les propositions dans `seeder/services_gov.yaml` (`statut: a_valider`),
   avec `rapports/services-gov.md` ;
2. on relit le fichier et on passe chaque proposition à `valide` ou `rejete` (le lien du service en ligne peut être
   corrigé ou effacé) ; `kifesh-seeder` n'applique que les propositions `valide`.

Relancer `kifesh-services-gov` garde les décisions déjà prises pour une même paire (titre du portail, fiche Dalil).

    kifesh-services-gov            # écrit services_gov.yaml et rapports/services-gov.md
"""

from __future__ import annotations

import argparse
import json
import sqlite3
import sys
import urllib.parse
from dataclasses import dataclass, field
from pathlib import Path

import yaml
from bs4 import BeautifulSoup, Tag

from kifesh_seeder.modele import Fiche
from kifesh_seeder.normalisation import normaliser_francais
from kifesh_seeder.reseau import Client, ErreurSource

RACINE = Path(__file__).resolve().parents[2]  # seeder/
SITE = "https://services.gov.tn"
LISTE_PAGES = f"{SITE}/wp-json/wp/v2/pages"
PROPOSITIONS = RACINE / "services_gov.yaml"
RAPPORT = RACINE / "rapports" / "services-gov.md"

SEUIL = 0.75  # score minimal d'une proposition, déjà restreinte au même ministère (FR → AR : scores serrés)
STATUTS = ("a_valider", "valide", "rejete")

# Champs du portail → nom court.
_CHAMPS = {
    "service": "service",
    "conditions d'acces au service": "conditions",
    "documents demandes": "documents",
    "etapes du service": "etapes",
    "parties intervenantes": "intervenants",
    "delais": "delais",
    "lieu de depot du dossier": "lieu_depot",
    "lieu d'obtention du service": "lieu_obtention",
    "delai d'obtention du service": "delai",
    "references legislatives et/ou reglementaires": "references",
    "tarifs": "tarifs",
}
_VIDES = {"", "-", "/", "aucun", "aucune", "neant", "neant.", "aucun.", "aucune."}

# Page du portail (mot du slug) → mot du nom français du ministère dans Dalil (`ministry_fr`). Les pages « je… »
# (événements de vie) qui mêlent plusieurs ministères n'en ont pas : leurs fiches reviennent sur une page ministère.
_MINISTERES = (
    ("enseignement-superieur", "enseignement supérieur"),
    ("je-poursuis-mes-etudes", "enseignement supérieur"),
    ("affaires-foncieres", "affaires foncières"),
    ("biens-de-letat", "affaires foncières"),
    ("affaires-sociales", "affaires sociales"),
    ("retraite", "affaires sociales"),
    ("couverture-sociale", "affaires sociales"),
    ("aide-sociale", "affaires sociales"),
    ("education", "éducation"),
    ("jinscris-mon-enfant", "éducation"),
    ("jeunesse-et-sport", "jeunesse"),
    ("affaires-etrangeres", "affaires étrangères"),
    ("finances", "finances"),
    ("impots", "finances"),
    ("equipement", "équipement"),
    ("je-construis", "équipement"),
    ("transport", "transport"),
    ("je-conduis", "transport"),
    ("defense", "défense"),
    ("affaires-religieuses", "affaires religieuses"),
    ("tourisme", "tourisme"),
    ("emploi", "emploi"),
    ("recrutement-et-formation", "emploi"),
    ("affaires-culturelles", "affaires culturelles"),
    ("culture", "affaires culturelles"),
    ("agriculture", "agriculture"),
    ("justice", "justice"),
    ("economie", "économie"),
    ("famille", "famille"),
    ("sante", "santé"),
    ("je-me-soigne", "santé"),
    ("industrie", "industrie"),
    ("commerce", "commerce"),
    ("environnement", "environnement"),
)

# Les liens d'une fiche sont des boutons (`div.ekit-btn-wraper a`). Un bouton est proposé comme service en ligne s'il
# vise un portail de démarches, ou une page précise (pas la simple page d'accueil d'un ministère).
_PORTAILS_EN_LIGNE = ("khadamet.gov.tn", "e-bawaba")
_LANGUES = {"ar", "fr", "en", "index.php", "index.html"}


class PropositionsInvalides(ValueError):
    pass


@dataclass
class FicheServices:
    titre: str
    page: str  # URL de la page du portail
    ministere: str = ""  # mot du ministère dans Dalil, vide si la page n'en a pas
    champs: dict[str, str] = field(default_factory=dict)
    liens: list[str] = field(default_factory=list)

    def champ(self, nom: str) -> str:
        texte = self.champs.get(nom, "")
        return "" if normaliser_francais(texte) in _VIDES else texte

    def pieces(self) -> list[str]:
        return [ligne.lstrip("-–•· ").strip() for ligne in self.champ("documents").splitlines() if ligne.strip(" -–•·")]

    def service_en_ligne(self) -> str:
        for lien in self.liens:
            adresse = urllib.parse.urlparse(lien)
            chemin = [m for m in adresse.path.split("/") if m and m.casefold() not in _LANGUES]
            if any(p in adresse.netloc for p in _PORTAILS_EN_LIGNE) or chemin or adresse.query:
                return lien
        return ""

    def completude(self) -> int:
        return sum(1 for nom in _CHAMPS.values() if self.champ(nom))


def _propre(texte: str) -> str:
    return " ".join(texte.split())


def _texte_champ(noeud: Tag) -> str:
    """Le contenu d'un champ, une ligne par paragraphe, puce ou retour à la ligne."""
    for br in noeud.find_all("br"):
        br.replace_with("\n")
    lignes = [_propre(l) for l in noeud.get_text("\n").splitlines()]
    return "\n".join(l for l in lignes if l)


def ministere_de_page(url: str) -> str:
    slug = urllib.parse.urlparse(url).path.strip("/")
    return next((ministere for mot, ministere in _MINISTERES if mot in slug), "")


def extraire_page(html: str, url: str) -> list[FicheServices]:
    """Les fiches d'une page ; une page sans bloc de fiche (accueil, aide, « Aucun service disponible ») en donne 0."""
    soupe = BeautifulSoup(html, "html.parser")
    ministere = ministere_de_page(url)
    fiches = []
    for bloc in soupe.select("details.e-n-accordion-item"):
        resume = bloc.find("summary")
        titres = [t for t in bloc.select("h6.eael-feature-list-title") if t.find_parent("details") is bloc]
        if resume is None or not titres:
            continue
        fiche = FicheServices(titre=_propre(resume.get_text(" ")), page=url, ministere=ministere)
        for titre in titres:
            nom = _CHAMPS.get(normaliser_francais(titre.get_text(" ")).replace("’", "'").rstrip(" :"))
            contenu = titre.find_next_sibling("p", class_="eael-feature-list-content")
            if nom is None or contenu is None:
                continue
            fiche.champs[nom] = _texte_champ(contenu)
        for lien in bloc.select("div.ekit-btn-wraper a[href]"):
            if lien.find_parent("details") is bloc and lien["href"].startswith("http") and lien["href"] not in fiche.liens:
                fiche.liens.append(lien["href"])
        if fiche.titre and fiche.champs:
            fiches.append(fiche)
    return fiches


def dedoublonner(fiches: list[FicheServices]) -> list[FicheServices]:
    """Une fiche par titre : celle d'une page ministère d'abord, puis la plus complète."""
    gardees: dict[str, FicheServices] = {}
    for fiche in fiches:
        cle = normaliser_francais(fiche.titre)
        actuelle = gardees.get(cle)
        if actuelle is None or (bool(fiche.ministere), fiche.completude()) > (
            bool(actuelle.ministere),
            actuelle.completude(),
        ):
            gardees[cle] = fiche
    return list(gardees.values())


def collecter(client: Client) -> list[FicheServices]:
    pages = json.loads(client.lire(LISTE_PAGES, {"per_page": "100", "_fields": "link"}))
    if not isinstance(pages, list) or not pages:
        raise ErreurSource(f"{LISTE_PAGES} : liste de pages vide ou illisible")
    fiches: list[FicheServices] = []
    for page in pages:
        url = page["link"]
        if not url.startswith(SITE):
            continue
        fiches += extraire_page(client.lire(url).decode("utf-8"), url)
    if not fiches:
        raise ErreurSource("services.gov.tn : aucune fiche trouvée (format changé ?)")
    return dedoublonner(fiches)


# --- Rapprochement avec Dalil ---


@dataclass
class Proposition:
    titre_fr: str
    page: str
    dalil: str
    dalil_titre: str
    score: float
    service_en_ligne: str = ""
    statut: str = "a_valider"

    def en_dict(self) -> dict[str, object]:
        d: dict[str, object] = {
            "titre_fr": self.titre_fr,
            "page": self.page,
            "dalil": self.dalil,
            "dalil_titre": self.dalil_titre,
            "score": round(self.score, 3),
        }
        if self.service_en_ligne:
            d["service_en_ligne"] = self.service_en_ligne
        d["statut"] = self.statut
        return d


def texte_vecteur(fiche: FicheServices) -> tuple[str, str]:
    """Titre et texte présentés à EmbeddingGemma : les pièces, à défaut la description du service."""
    pieces = " ; ".join(fiche.pieces())
    return fiche.titre, (pieces or fiche.champ("service"))[:600]


def rapprocher(
    fiches: list[FicheServices], vecteurs_services: list[list[float]], dalil: list[tuple[str, str, str, list[float]]]
) -> tuple[list[Proposition], list[FicheServices]]:
    """Pour chaque fiche du portail, la fiche Dalil la plus proche du même ministère, si son score atteint [SEUIL].

    `dalil` : (id, titre arabe, ministry_fr, vecteur). Une fiche Dalil ne reçoit qu'une proposition, la meilleure.
    Renvoie les propositions et les fiches du portail restées sans correspondance.
    """
    meilleures: dict[str, Proposition] = {}
    sans: list[FicheServices] = []
    for fiche, v in zip(fiches, vecteurs_services, strict=True):
        candidates = [d for d in dalil if fiche.ministere and fiche.ministere in d[2].casefold()]
        score, choisie = max(((sum(a * b for a, b in zip(v, d[3])), d) for d in candidates), default=(0.0, None))
        if choisie is None or score < SEUIL:
            sans.append(fiche)
            continue
        proposition = Proposition(fiche.titre, fiche.page, choisie[0], choisie[1], score, fiche.service_en_ligne())
        actuelle = meilleures.get(choisie[0])
        if actuelle is None or score > actuelle.score:
            if actuelle is not None:
                sans.append(next(f for f in fiches if f.titre == actuelle.titre_fr))
            meilleures[choisie[0]] = proposition
        else:
            sans.append(fiche)
    return sorted(meilleures.values(), key=lambda p: (p.page, p.titre_fr)), sans


# --- Fichier des propositions ---

ENTETE = """\
# Rapprochements services.gov.tn → Dalil, écrits par `kifesh-services-gov` (voir services_gov.py).
# Relire chaque entrée : le titre du portail (titre_fr) et la fiche Dalil (dalil_titre) décrivent-ils la même
# démarche ? Passer `statut` à `valide` ou `rejete`. `service_en_ligne` peut être corrigé ou supprimé.
# Seules les entrées `valide` entrent dans la base : titre français, service en ligne, page du portail en source.
"""


def charger(chemin: Path = PROPOSITIONS) -> list[Proposition]:
    if not chemin.exists():
        return []
    doc = yaml.safe_load(chemin.read_text(encoding="utf-8")) or []
    if not isinstance(doc, list):
        raise PropositionsInvalides(f"{chemin.name} : une liste de propositions est attendue")
    propositions = []
    for i, e in enumerate(doc, start=1):
        try:
            p = Proposition(
                titre_fr=str(e["titre_fr"]),
                page=str(e["page"]),
                dalil=str(e["dalil"]),
                dalil_titre=str(e.get("dalil_titre", "")),
                score=float(e.get("score", 0.0)),
                service_en_ligne=str(e.get("service_en_ligne") or ""),
                statut=str(e.get("statut", "a_valider")),
            )
        except (KeyError, TypeError, ValueError) as erreur:
            raise PropositionsInvalides(f"{chemin.name}, entrée {i} : {erreur!r}") from erreur
        if p.statut not in STATUTS:
            raise PropositionsInvalides(f"{chemin.name}, entrée {i} : statut « {p.statut} » ({', '.join(STATUTS)})")
        if not p.page.startswith(SITE) or not p.dalil.startswith("dalil:"):
            raise PropositionsInvalides(f"{chemin.name}, entrée {i} : page hors du portail ou fiche non Dalil")
        if p.service_en_ligne and not p.service_en_ligne.startswith(("https://", "http://")):
            raise PropositionsInvalides(f"{chemin.name}, entrée {i} : service_en_ligne n'est pas une URL")
        propositions.append(p)
    return propositions


def fusionner_decisions(nouvelles: list[Proposition], anciennes: list[Proposition]) -> list[Proposition]:
    """Garde le statut et le lien relus d'une même paire (titre du portail, fiche Dalil)."""
    relues = {(normaliser_francais(a.titre_fr), a.dalil): a for a in anciennes if a.statut != "a_valider"}
    for p in nouvelles:
        ancienne = relues.get((normaliser_francais(p.titre_fr), p.dalil))
        if ancienne is not None:
            p.statut = ancienne.statut
            p.service_en_ligne = ancienne.service_en_ligne
    return nouvelles


def ecrire(propositions: list[Proposition], chemin: Path = PROPOSITIONS) -> None:
    corps = yaml.safe_dump(
        [p.en_dict() for p in propositions], allow_unicode=True, sort_keys=False, width=1000, default_flow_style=False
    )
    chemin.write_text(ENTETE + "\n" + corps, encoding="utf-8")


def appliquer(fiches: list[Fiche], propositions: list[Proposition]) -> int:
    """Enrichit les fiches Dalil des propositions `valide`. Une fiche Dalil inconnue arrête le build."""
    par_id = {f.id: f for f in fiches}
    valides = [p for p in propositions if p.statut == "valide"]
    inconnues = sorted({p.dalil for p in valides} - par_id.keys())
    if inconnues:
        raise PropositionsInvalides(f"{PROPOSITIONS.name} : fiches Dalil absentes de la collecte {', '.join(inconnues)}")
    vues: set[str] = set()
    for p in valides:
        if p.dalil in vues:
            raise PropositionsInvalides(f"{PROPOSITIONS.name} : {p.dalil} validée deux fois")
        vues.add(p.dalil)
        fiche = par_id[p.dalil]
        fiche.title_fr = fiche.title_fr or p.titre_fr
        fiche.online_service_url = fiche.online_service_url or p.service_en_ligne
        if p.page not in fiche.sources:
            fiche.sources.append(p.page)
    return len(valides)


# --- Rapport ---


def rapport(fiches: list[FicheServices], propositions: list[Proposition], sans: list[FicheServices]) -> str:
    statuts = {s: sum(1 for p in propositions if p.statut == s) for s in STATUTS}
    lignes = [
        "# services.gov.tn → Dalil",
        "",
        f"- Fiches du portail (une par titre) : {len(fiches)}, dont {sum(1 for f in fiches if f.pieces())} avec des "
        + f"pièces à fournir et {sum(1 for f in fiches if f.ministere)} rattachées à un ministère de Dalil",
        f"- Propositions (même ministère, score ≥ {SEUIL}) : {len(propositions)} — "
        + ", ".join(f"{s} {n}" for s, n in statuts.items()),
        "- Validées avec un service en ligne : "
        + str(sum(1 for p in propositions if p.statut == "valide" and p.service_en_ligne)),
        f"- Sans correspondance : {len(sans)}",
        "",
        "## Sans correspondance, par page",
        "",
        "Démarches que Dalil n'a peut-être pas (ou formulées trop différemment) : candidates pour une fiche propre.",
        "",
    ]
    par_page: dict[str, list[str]] = {}
    for f in sans:
        par_page.setdefault(f.page, []).append(f.titre)
    for page in sorted(par_page, key=lambda p: (-len(par_page[p]), p)):
        lignes.append(f"### {page} ({len(par_page[page])})")
        lignes.append("")
        lignes += [f"- {t}" for t in sorted(par_page[page])]
        lignes.append("")
    return "\n".join(lignes)


# --- Commande ---


def _vecteurs_dalil(base: Path) -> list[tuple[str, str, str, list[float]]]:
    from kifesh_seeder.vecteurs import depuis_octets

    connexion = sqlite3.connect(base)
    try:
        lignes = connexion.execute(
            "SELECT p.id, p.title_ar, coalesce(p.ministry_fr, ''), e.vector FROM procedures p "
            "JOIN embeddings e ON e.procedure_id = p.id WHERE p.source = 'dalil'"
        ).fetchall()
    finally:
        connexion.close()
    if not lignes:
        raise ErreurSource(f"{base} : aucune fiche Dalil avec vecteur (lancer kifesh-seeder d'abord)")
    return [(i, t, m, depuis_octets(v)) for i, t, m, v in lignes]


def main(argv: list[str] | None = None) -> int:
    from kifesh_seeder.vecteurs import (
        DIMENSION,
        EMBEDDINGGEMMA,
        Cache,
        ErreurModele,
        TexteTropLong,
        Vectoriseur,
        consigne_fiche,
        couper,
        obtenir_modele,
    )

    parser = argparse.ArgumentParser(prog="kifesh-services-gov", description=__doc__.split("\n\n")[0])
    parser.add_argument("--base", type=Path, default=RACINE / "out" / "kifesh.db")
    parser.add_argument("--cache", type=Path, default=RACINE / "out" / "cache")
    parser.add_argument("--modeles", type=Path, default=RACINE / "out" / "modeles")
    parser.add_argument("--rafraichir", action="store_true", help="ignorer le cache et relire le portail")
    args = parser.parse_args(argv)
    try:
        client = Client(args.cache, rafraichir=args.rafraichir, intervalle=2.0)  # pages lourdes : 2 s entre deux
        fiches = collecter(client)
        dalil = _vecteurs_dalil(args.base)
        cache = Cache(args.cache / "vecteurs.sqlite", EMBEDDINGGEMMA)
        vectoriseur = Vectoriseur(obtenir_modele(args.modeles))
        vecteurs = []
        try:
            for fiche in fiches:
                titre, texte = texte_vecteur(fiche)
                try:
                    v = cache.vecteur(consigne_fiche(titre, texte), vectoriseur)
                except TexteTropLong:
                    v = cache.vecteur(consigne_fiche(titre, ""), vectoriseur)
                vecteurs.append(couper(v, DIMENSION))
        finally:
            cache.fermer()
        propositions, sans = rapprocher(fiches, vecteurs, dalil)
        propositions = fusionner_decisions(propositions, charger())
        ecrire(propositions)
        RAPPORT.parent.mkdir(exist_ok=True)
        RAPPORT.write_text(rapport(fiches, propositions, sans), encoding="utf-8")
    except (ErreurSource, ErreurModele, PropositionsInvalides) as erreur:
        print(f"ÉCHEC : {erreur}", file=sys.stderr)
        return 1
    print(
        f"{len(fiches)} fiches du portail ({client.appels_reseau} appels réseau), {len(propositions)} propositions "
        f"dans {PROPOSITIONS}, rapport : {RAPPORT}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
