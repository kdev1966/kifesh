"""Guide « الإرشاد الإداري / Vos Démarches » du ministère de l'Intérieur (claudedocs/spike-interieur.md).

Chaque page contient des blocs repliables ; dans un bloc, un `h3` donne le cas et chaque `h4` ouvre une fiche (la page
du passeport a plusieurs `h4` par bloc : Tunisie / étranger). Après le `h4`, un intitulé `div.alert` annonce chaque
section, suivie de listes `ol`/`ul` (parfois imbriquées) ou d'un paragraphe. Les pages arabe et française présentent
les mêmes fiches dans le même ordre : on les apparie par position et on vérifie qu'elles sont aussi nombreuses.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field

from bs4 import BeautifulSoup, Tag

from kifesh_seeder.modele import Fiche, Sections
from kifesh_seeder.reseau import Client, ErreurSource

BASE = "https://services.interieur.gov.tn/wap/{langue}/docs/demarches/{page}.html"
PAGES = ("01", "02", "03", "05", "07", "08")
MINISTERE_AR = "وزارة الداخلية"
MINISTERE_FR = "Ministère de l'Intérieur"
DATE_CONTENU = 1356998400  # 01/01/2013 : les pages portent « © 2013 »

# Intitulé de section → champ. On cherche un mot-clé, l'orthographe varie d'une page à l'autre.
_INTITULES = (
    ("conditions", ("شروط", "condition")),
    ("documents", ("الوثائق", "pièces")),
    ("lieu", ("مكان", "lieu")),
    ("delai", ("أجل", "الآجال", "délai")),
)


@dataclass
class FicheBrute:
    cas: str
    titre: str
    sections: dict[str, list[str]] = field(default_factory=dict)


def _propre(texte: str) -> str:
    texte = " ".join(texte.split())
    return texte.rstrip(",،").strip()


def _champ(intitule: str) -> str:
    bas = intitule.casefold()
    for champ, mots in _INTITULES:
        if any(mot in bas for mot in mots):
            return champ
    raise ErreurSource(f"intitulé de section inconnu dans le guide de l'Intérieur : {intitule!r}")


def _elements(liste: Tag) -> list[str]:
    """Les puces d'une liste ; une sous-liste est rattachée à la puce qui la précède (« - sous-point »)."""
    elements: list[str] = []
    for enfant in liste.find_all(recursive=False):
        if enfant.name == "li":
            sous_listes = enfant.find_all(["ul", "ol"], recursive=False)
            for sous in sous_listes:
                sous.extract()
            elements.append(_propre(enfant.get_text(" ")))
            for sous in sous_listes:
                elements[-1] += "".join(f"\n- {s}" for s in _elements(sous))
        elif enfant.name in ("ul", "ol"):
            sous = "".join(f"\n- {s}" for s in _elements(enfant))
            if elements:
                elements[-1] += sous
            else:
                elements.append(sous.lstrip("\n"))
    return [e for e in elements if e]


def extraire_page(html: str) -> list[FicheBrute]:
    soupe = BeautifulSoup(html, "html.parser")
    fiches: list[FicheBrute] = []
    for bloc in soupe.find_all("div", attrs={"data-role": "collapsible"}):
        cas = ""
        courante: FicheBrute | None = None
        champ: str | None = None
        for noeud in bloc.find_all(recursive=False):
            if noeud.name == "h3":
                cas = _propre(noeud.get_text(" "))
            elif noeud.name == "h4":
                courante = FicheBrute(cas=cas, titre=_propre(noeud.get_text(" ")).rstrip(".").strip())
                fiches.append(courante)
                champ = None
            elif noeud.name == "div" and "alert" in (noeud.get("class") or []):
                champ = _champ(_propre(noeud.get_text(" ")))
            elif noeud.name in ("ul", "ol", "p") and courante is not None and champ is not None:
                lignes = _elements(noeud) if noeud.name != "p" else [_propre(noeud.get_text(" "))]
                courante.sections.setdefault(champ, []).extend(l for l in lignes if l)
    if not fiches:
        raise ErreurSource("guide de l'Intérieur : aucune fiche trouvée (format changé ?)")
    for brute in fiches:
        if "documents" not in brute.sections:
            raise ErreurSource(f"guide de l'Intérieur : « {brute.titre} » n'a pas de pièces à fournir")
    return fiches


def _sections(brute: FicheBrute) -> Sections:
    s = brute.sections
    return Sections(
        conditions=s.get("conditions", []),
        documents=s.get("documents", []),
        lieu="\n".join(s.get("lieu", [])),
        delai="\n".join(s.get("delai", [])),
    )


def apparier(page: str, arabe: list[FicheBrute], francais: list[FicheBrute], fetched_at: int) -> list[Fiche]:
    if len(arabe) != len(francais):
        raise ErreurSource(
            f"guide de l'Intérieur, page {page} : {len(arabe)} fiches en arabe, {len(francais)} en français"
        )
    fiches = []
    for rang, (ar, fr) in enumerate(zip(arabe, francais, strict=True), start=1):
        a_l_etranger = "بالخارج" in ar.titre or "بالخارج" in ar.cas
        fiche = Fiche(
            id=f"interieur:{page}-{rang}",
            source="interieur",
            source_url=BASE.format(langue="ar", page=page),
            title_ar=ar.titre,
            title_fr=fr.titre,
            sections_ar=_sections(ar),
            sections_fr=_sections(fr),
            ministry_ar=MINISTERE_AR,
            ministry_fr=MINISTERE_FR,
            audience="etranger" if a_l_etranger else "tunisie",
            content_date=DATE_CONTENU,
            fetched_at=fetched_at,
        )
        fiche.verifier()
        fiches.append(fiche)
    return fiches


def collecter(client: Client, fetched_at: int) -> list[Fiche]:
    fiches: list[Fiche] = []
    for page in PAGES:
        pages = {langue: client.lire(BASE.format(langue=langue, page=page)).decode("utf-8") for langue in ("ar", "fr")}
        if not re.search(r"Minist[eè]re de l.Int[ée]rieur", pages["fr"]):
            raise ErreurSource(f"guide de l'Intérieur, page {page} : ce n'est plus la page attendue")
        fiches += apparier(page, extraire_page(pages["ar"]), extraire_page(pages["fr"]), fetched_at)
    return fiches
