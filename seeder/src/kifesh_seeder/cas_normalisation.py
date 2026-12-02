"""Cas de test « entrée → sortie » de la normalisation, pour le portage Kotlin de l'app (PRD § 5.1).

Le fichier produit est versionné dans `app/src/test/resources/normalisation/cas.json`. L'app le rejoue ; un test du
seeder vérifie qu'il est à jour. Toute différence entre seeder et app fait donc échouer l'un des deux.

    kifesh-cas-normalisation          # réécrit le fichier
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import yaml
from darija import to_arabic

from kifesh_seeder.normalisation import normaliser_arabe, normaliser_francais, texte_fts, variantes_question

RACINE = Path(__file__).resolve().parents[2]  # seeder/
SORTIE = RACINE.parent / "app" / "src" / "test" / "resources" / "normalisation" / "cas.json"

# Entrées choisies pour couvrir chaque règle ; les alias de alias.yaml s'y ajoutent.
ENTREES_FIXES = [
    "",
    "   ",
    "جَوَازُ الســفر",
    "إستمارة أُمّ آمال ٱلبيت",
    "مستشفى مسؤول قائمة",
    "بطاقة التعريف، جواز السفر؟ «الوطنية»",
    "البطاقة عدد ٣ و۴ و 5",
    "ڨلب ڥيلا پاكو چاي گاز",
    "برشاااا",
    "ﻻ إله",  # ligature, NFKC
    "كيفاش نخرج الباسبور",
    "شنوة الأوراق اللازمة باش نجدد بطاقة التعريف؟",
    "ضاعتلي لاكارط",
    "kifesh nkharej el passeport",
    "kifech n5arej bta9a",
    "9alb 3ala m3a bara7 barcha",
    "3'ali 7'obz 6'har 2'ana",
    "chnowa el wraa9 elli lezmin",
    "sch ph aa ee ii oo ss ou x",
    "Echhada el 3ilmiya",
    "Où renouveler ma carte d'identité ?",
    "  Carte d'IDENTITÉ   nationale ",
    "Extrait de naissance — e-bawaba.tn",
    "Straße Œuvre çà",
    "passeport biométrique (CIN) 2024",
    "Bulletin n° 3 : demande en ligne",
    "carte grise et permis",
    "بطاقة التعريف\tالوطنية\n",
    "iPhone 13",
    "Carte d'identité بطاقة التعريف",
    "طلب_خاص 12/2024",
    "à l'étranger",
]


def _alias_textes() -> list[str]:
    doc = yaml.safe_load((RACINE / "alias.yaml").read_text(encoding="utf-8")) or {}
    textes = []
    for langues in doc.values():
        for liste in langues.values():
            textes += [str(t) for t in liste]
    return textes


def cas() -> list[dict[str, object]]:
    vus: set[str] = set()
    sortie = []
    for entree in ENTREES_FIXES + _alias_textes():
        if entree in vus:
            continue
        vus.add(entree)
        sortie.append(
            {
                "entree": entree,
                "arabe": normaliser_arabe(entree),
                "francais": normaliser_francais(entree),
                "vers_arabe": to_arabic(entree),
                "variantes": variantes_question(entree),
                "fts": texte_fts(entree),
            }
        )
    return sortie


def contenu() -> str:
    return json.dumps(cas(), ensure_ascii=False, indent=1) + "\n"


def main() -> int:
    SORTIE.parent.mkdir(parents=True, exist_ok=True)
    SORTIE.write_text(contenu(), encoding="utf-8")
    print(f"{SORTIE} : {len(cas())} cas")
    return 0


if __name__ == "__main__":
    sys.exit(main())
