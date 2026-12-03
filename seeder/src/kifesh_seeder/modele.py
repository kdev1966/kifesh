"""Une fiche de démarche, commune aux trois sources (PRD § 7.1)."""

from __future__ import annotations

import hashlib
import json
from dataclasses import asdict, dataclass, field

from kifesh_seeder.normalisation import normaliser_arabe, normaliser_francais

SOURCES = ("dalil", "interieur", "manuel")
AUDIENCES = ("tunisie", "etranger", "tous")


@dataclass
class Sections:
    """Le contenu officiel d'une fiche, recopié tel quel, jamais réécrit."""

    conditions: list[str] = field(default_factory=list)
    documents: list[str] = field(default_factory=list)
    etapes: list[str] = field(default_factory=list)
    lieu: str = ""
    delai: str = ""
    frais: str = ""
    textes_de_loi: list[str] = field(default_factory=list)

    def est_vide(self) -> bool:
        return not any(asdict(self).values())

    def en_json(self) -> str:
        return json.dumps(asdict(self), ensure_ascii=False, sort_keys=True)


@dataclass
class Fiche:
    id: str
    source: str
    source_url: str
    title_ar: str
    sections_ar: Sections
    fetched_at: int
    title_fr: str = ""
    sections_fr: Sections | None = None
    online_service_url: str = ""
    ministry_ar: str = ""
    ministry_fr: str = ""
    structure_ar: str = ""
    audience: str = "tous"
    fee_amount: float | None = None
    update_note_ar: str = ""
    update_note_fr: str = ""
    content_date: int | None = None
    sources: list[str] = field(default_factory=list)  # URLs officielles citées ; source_url par défaut
    is_preseeded: bool = True

    def __post_init__(self) -> None:
        if not self.sources:
            self.sources = [self.source_url]

    def verifier(self) -> None:
        """Refuse une fiche incomplète : mieux vaut une erreur au build qu'une fiche vide dans l'app."""
        prefixe = f"{self.source}:"
        if self.source not in SOURCES or not self.id.startswith(prefixe):
            raise ValueError(f"{self.id} : source « {self.source} » invalide ou id sans le préfixe {prefixe}")
        if self.audience not in AUDIENCES:
            raise ValueError(f"{self.id} : audience « {self.audience} » inconnue")
        if not self.title_ar.strip():
            raise ValueError(f"{self.id} : titre arabe manquant")
        if not self.source_url.startswith("https://"):
            raise ValueError(f"{self.id} : source_url doit être en https ({self.source_url!r})")
        if self.sections_ar.est_vide():
            raise ValueError(f"{self.id} : aucune section en arabe")

    def content_hash(self) -> str:
        """SHA-256 du contenu normalisé : change seulement si le texte officiel change (PRD § 4, point 4)."""
        morceaux = [
            normaliser_arabe(self.title_ar),
            normaliser_arabe(self.sections_ar.en_json()),
            normaliser_francais(self.title_fr),
            normaliser_francais(self.sections_fr.en_json()) if self.sections_fr else "",
            normaliser_arabe(self.update_note_ar),
            normaliser_francais(self.update_note_fr),
        ]
        return hashlib.sha256("\x1f".join(morceaux).encode("utf-8")).hexdigest()
