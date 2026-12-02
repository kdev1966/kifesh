"""Alias écrits à la main (`seeder/alias.yaml`) : comment les gens nomment une démarche (PRD § 4, point 5).

Format : un identifiant de fiche, puis une liste de mots par langue.

```yaml
interieur:02-1:
  darija: [باسبور, نخرج باسبور]
  arabizi: [passbor]
  fr: [passeport]
  ar: [جواز السفر]
```

Le texte arabe et darija est normalisé comme l'arabe ; le français et l'arabizi comme le français. Une question en
lettres latines est cherchée sous ces deux formes (`variantes_question`), donc l'arabizi n'a pas besoin d'être aussi
transcrit en arabe ici.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import yaml

from kifesh_seeder.normalisation import normaliser_arabe, normaliser_francais

LANGUES = ("darija", "ar", "fr", "arabizi")


class AliasInvalide(ValueError):
    pass


@dataclass(frozen=True)
class Alias:
    procedure_id: str
    texte: str
    norm: str
    lang: str


def normaliser_alias(texte: str, lang: str) -> str:
    return normaliser_arabe(texte) if lang in ("darija", "ar") else normaliser_francais(texte)


def charger(chemin: Path) -> list[Alias]:
    if not chemin.exists():
        return []
    doc = yaml.safe_load(chemin.read_text(encoding="utf-8")) or {}
    if not isinstance(doc, dict):
        raise AliasInvalide(f"{chemin.name} : un dictionnaire « identifiant de fiche → langues » est attendu")
    alias: list[Alias] = []
    for procedure_id, langues in doc.items():
        if not isinstance(langues, dict) or not langues:
            raise AliasInvalide(f"{chemin.name} : {procedure_id} n'a aucune langue")
        for lang, textes in langues.items():
            if lang not in LANGUES:
                raise AliasInvalide(
                    f"{chemin.name} : {procedure_id} : langue « {lang} » inconnue ({', '.join(LANGUES)})"
                )
            if not isinstance(textes, list):
                raise AliasInvalide(f"{chemin.name} : {procedure_id}.{lang} doit être une liste")
            for texte in textes:
                texte = " ".join(str(texte).split())
                if texte:
                    alias.append(Alias(str(procedure_id), texte, normaliser_alias(texte, lang), lang))
    return alias
