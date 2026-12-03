"""dalil.gov.tn : API JSON publique du portail des démarches (claudedocs/spike-dalil.md).

La liste des ministères (`99`) donne leur nom arabe ; une requête « par ministère » (`206`) renvoie toutes ses fiches,
déjà découpées en champs. Les identifiants de requête sont dans `REQUETES` : s'ils changent côté Dalil, on ne
modifie que cette table.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field

from kifesh_seeder.modele import Fiche, Sections
from kifesh_seeder.reseau import Client, ErreurSource

API = "https://dalil.gov.tn/api-gateway/frontoffice-service"
REQUETES = {
    "ministeres": f"{API}/request/public/json-data/99",
    "par_ministere": f"{API}/elastic-request/public/json-data/206",
    # Utilisées par l'app (PRD § 6) : recherche d'une question manquée, rafraîchissement d'une fiche par uuid.
    "recherche": f"{API}/elastic-request/public/json-data/176",
    "entete": f"{API}/request/public/json-data/110",
    "conditions": f"{API}/request/public/json-data/113",
    "documents": f"{API}/request/public/json-data/114",
    "etapes": f"{API}/request/public/json-data/115",
    "lois": f"{API}/request/public/json-data/116",
}
INDEX = "pnpa_procedure"
LIEN_FICHE = "https://dalil.gov.tn/frontoffice/map/procedure/{uuid}"
MINISTERE_ETRANGER_FR = "Ministère des Affaires étrangères"  # ses fiches sont consulaires
LIEUX_MAX = 3


@dataclass
class Collecte:
    fiches: list[Fiche] = field(default_factory=list)
    rejets: list[str] = field(default_factory=list)  # « uuid : raison »
    doublons: int = 0
    annonces: int = 0  # total annoncé par la liste des ministères


def _textes(elements: list[dict] | None, cle: str, ordre: bool = False) -> list[str]:
    elements = list(elements or [])
    if ordre:
        elements.sort(key=lambda e: e.get("display_order") or 0)
    textes = (" ".join(str(e.get(cle) or "").split()) for e in elements)
    return [t for t in textes if t]


def _libelles(elements: list[dict] | None) -> list[str]:
    vus: list[str] = []
    for e in elements or []:
        libelle = " ".join(str(e.get("label") or "").split())
        if libelle and libelle not in vus:
            vus.append(libelle)
    return vus


def _lieux(fiche: dict) -> str:
    """Les bureaux qui reçoivent le dossier ; au-delà de quelques-uns, l'app renvoie vers la page Dalil."""
    bureaux: list[dict] = [
        b for r in fiche.get("rel_structure_receiving") or [] for b in r.get("receiving_structure") or []
    ]
    libelles = _libelles(bureaux)
    if len(libelles) > LIEUX_MAX:
        return "، ".join(libelles[:LIEUX_MAX]) + " …"
    return "، ".join(libelles)


def _montant(valeur: object) -> float | None:
    try:
        montant = float(valeur)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return None
    return montant if montant > 0 else None


def _frais(fiche: dict, montant: float | None) -> str:
    if fiche.get("procedure_fee") is False:
        return "مجانية"
    if montant is not None:
        return f"{montant:g} دينار"
    return "بمقابل" if fiche.get("procedure_fee") else ""


def lire_fiche(brute: dict, ministere_fr: str, fetched_at: int) -> Fiche:
    uuid = str(brute.get("uuid") or "").strip()
    if not uuid:
        raise ValueError("fiche sans uuid")
    montant = _montant(brute.get("fee_amount"))
    ministere_ar = "، ".join(_libelles(brute.get("ministry")))
    publication = brute.get("publication_date")
    fiche = Fiche(
        id=f"dalil:{uuid}",
        source="dalil",
        source_url=LIEN_FICHE.format(uuid=uuid),
        title_ar=" ".join(str(brute.get("legal_name_ar") or "").split()),
        sections_ar=Sections(
            conditions=_textes(brute.get("necessary_condition"), "procedure_necessary_condition"),
            documents=_textes(brute.get("required_document"), "procedure_required_document"),
            etapes=_textes(brute.get("completion_stage"), "procedure_completion_stage", ordre=True),
            lieu=_lieux(brute),
            delai=" ".join(str(brute.get("procedure_processing_deadline") or "").split()),
            frais=_frais(brute, montant),
            textes_de_loi=_textes(brute.get("legal_reference"), "procedure_legal_reference", ordre=True),
        ),
        ministry_ar=ministere_ar,
        ministry_fr=ministere_fr,
        structure_ar="، ".join(_libelles(brute.get("structure"))),
        audience="etranger" if ministere_fr.startswith(MINISTERE_ETRANGER_FR) else "tous",
        fee_amount=montant,
        content_date=int(publication) // 1000 if isinstance(publication, int | float) else None,
        fetched_at=fetched_at,
    )
    fiche.verifier()
    return fiche


def _json(client: Client, url: str, params: dict[str, str] | None = None) -> object:
    corps = client.lire(url, params)
    try:
        return json.loads(corps)
    except json.JSONDecodeError as erreur:
        raise ErreurSource(f"Dalil {url} : réponse qui n'est pas du JSON") from erreur


def collecter(client: Client, fetched_at: int) -> Collecte:
    ministeres = _json(client, REQUETES["ministeres"])
    if not isinstance(ministeres, list) or not ministeres or "ministry_name_ar" not in ministeres[0]:
        raise ErreurSource("Dalil : la liste des ministères a changé de format")

    collecte = Collecte()
    vus: set[str] = set()
    for ministere in ministeres:
        annonce = int(ministere.get("published_procedure_count") or 0)
        collecte.annonces += annonce
        if annonce == 0:
            continue
        nom_ar, nom_fr = ministere["ministry_name_ar"], " ".join(str(ministere.get("ministry_name_fr") or "").split())
        reponse = _json(client, REQUETES["par_ministere"], {"param1": INDEX, "param2": nom_ar})
        if not isinstance(reponse, dict) or not isinstance(reponse.get("data"), list):
            raise ErreurSource(f"Dalil : réponse inattendue pour {nom_fr}")
        if reponse.get("hasNext"):
            raise ErreurSource(
                f"Dalil : {nom_fr} est paginé ({reponse.get('total')} fiches), la collecte serait partielle"
            )
        for brute in reponse["data"]:
            uuid = str(brute.get("uuid") or "")
            if uuid in vus:
                collecte.doublons += 1
                continue
            vus.add(uuid)
            try:
                collecte.fiches.append(lire_fiche(brute, nom_fr, fetched_at))
            except ValueError as erreur:
                collecte.rejets.append(f"{uuid or '?'} : {erreur}")
    return collecte
