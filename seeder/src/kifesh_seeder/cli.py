"""`kifesh-seeder` : collecte les trois sources (et les compléments relus de services.gov.tn), écrit `kifesh.db` avec son rapport, puis les vecteurs (PRD § 4)."""

from __future__ import annotations

import argparse
import datetime as dt
import json
import sys
from pathlib import Path

from kifesh_seeder import alias as module_alias
from kifesh_seeder import base, dalil, interieur, manuel, rapport, services_gov, vecteurs
from kifesh_seeder.reseau import Client, ErreurSource

RACINE = Path(__file__).resolve().parents[2]  # le dossier seeder/


def construire(args: argparse.Namespace) -> int:
    maintenant = dt.datetime.now(dt.UTC)
    fetched_at = int(maintenant.timestamp())
    client = Client(args.cache, rafraichir=args.rafraichir)

    manuelles = manuel.charger(RACINE / "fiches", fetched_at)  # d'abord : une erreur de YAML coûte zéro appel réseau
    tous_alias = module_alias.charger(RACINE / "alias.yaml")
    propositions = services_gov.charger()
    fiches_interieur = interieur.collecter(client, fetched_at)
    collecte_dalil = dalil.collecter(client, fetched_at)

    fiches = collecte_dalil.fiches + fiches_interieur + manuelles.fiches
    manuel.appliquer_notes(fiches, manuelles.notes)
    enrichies = services_gov.appliquer(fiches, propositions)

    ids = {f.id for f in fiches}
    en_attente = {f"manuel:{Path(n).stem}" for n in manuelles.a_relire}
    alias_ecartes = sorted(
        {a.procedure_id for a in tous_alias if a.procedure_id not in ids and a.procedure_id in en_attente}
    )
    alias_livres = [a for a in tous_alias if a.procedure_id in ids]
    inconnus = sorted({a.procedure_id for a in tous_alias} - ids - en_attente)
    if inconnus:
        raise manuel.FicheInvalide(f"alias.yaml : fiches inconnues {', '.join(inconnus)}")

    r = rapport.Rapport(
        date=maintenant,
        fiches=fiches,
        alias=len(alias_livres),
        dalil_annonces=collecte_dalil.annonces,
        dalil_rejets=collecte_dalil.rejets,
        dalil_doublons=collecte_dalil.doublons,
        a_relire=manuelles.a_relire,
        alias_ecartes=alias_ecartes,
        appels_reseau=client.appels_reseau,
    )
    chemin_empreintes = RACINE / "rapports" / "empreintes.json"
    precedent = rapport.lire_empreintes(chemin_empreintes)
    baisses = rapport.baisses(r.par_source(), precedent)
    if baisses and not args.accepter_baisse:
        raise ErreurSource(
            "trop de fiches perdues (relancer avec --accepter-baisse après vérification) : " + " ; ".join(baisses)
        )

    base.ecrire(
        args.sortie,
        fiches,
        alias_livres,
        {
            "seed_date": maintenant.isoformat(timespec="seconds"),
            "dalil_requetes": json.dumps(dalil.REQUETES),
            "dalil_index": dalil.INDEX,
        },
    )
    (RACINE / "rapports").mkdir(exist_ok=True)
    (RACINE / "rapports" / "collecte.md").write_text(rapport.markdown(r, precedent), encoding="utf-8")
    chemin_empreintes.write_text(json.dumps(r.empreintes(), indent=0, sort_keys=True) + "\n", encoding="utf-8")

    taille = args.sortie.stat().st_size / 1e6
    print(f"{args.sortie} : {len(fiches)} fiches {dict(r.par_source())}, {len(alias_livres)} alias, {taille:.1f} Mo")
    print(f"rapport : {RACINE / 'rapports' / 'collecte.md'}")
    print(f"services.gov.tn : {enrichies} fiches Dalil enrichies ({services_gov.PROPOSITIONS.name})")
    if manuelles.a_relire:
        print(f"en attente de relecture (non livrées) : {', '.join(manuelles.a_relire)}")
    if args.sans_vecteurs:
        return 0
    return vecteurs.main(["--base", str(args.sortie)])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="kifesh-seeder", description=__doc__)
    parser.add_argument("--sortie", type=Path, default=RACINE / "out" / "kifesh.db")
    parser.add_argument("--cache", type=Path, default=RACINE / "out" / "cache")
    parser.add_argument("--rafraichir", action="store_true", help="ignorer le cache et rappeler les sites")
    parser.add_argument(
        "--accepter-baisse", action="store_true", help="écrire la base même si une source a perdu >10 %%"
    )
    parser.add_argument("--sans-vecteurs", action="store_true", help="ne pas calculer les vecteurs EmbeddingGemma")
    args = parser.parse_args(argv)
    try:
        return construire(args)
    except (ErreurSource, manuel.FicheInvalide, module_alias.AliasInvalide, services_gov.PropositionsInvalides) as erreur:
        print(f"ÉCHEC : {erreur}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
