import json

import pytest

from kifesh_seeder.modele import Fiche, Sections
from kifesh_seeder.services_gov import (
    FicheServices,
    Proposition,
    PropositionsInvalides,
    appliquer,
    charger,
    collecter,
    dedoublonner,
    ecrire,
    extraire_page,
    fusionner_decisions,
    rapprocher,
)

URL = "https://services.gov.tn/transport-et-vehicules/"


def _champ(titre: str, contenu: str) -> str:
    return (
        '<div class="eael-feature-list-content-box">'
        f'<h6 class="eael-feature-list-title">{titre}</h6><p class="eael-feature-list-content">{contenu}</p></div>'
    )


def _bloc(titre: str, champs: str, bouton: str = "") -> str:
    lien = f'<div class="ekit-btn-wraper"><a href="{bouton}">Accéder</a></div>' if bouton else ""
    return (
        f'<details class="e-n-accordion-item"><summary><div> {titre} </div></summary>'
        f'<div role="region">{champs}{lien}</div></details>'
    )


PAGE = f"""<html><body>
<a class="ast-custom-button-link" href="https://khadamet.gov.tn/en-tete">En-tête du site</a>
{_bloc(
    "Demande d’effectuer une modification majeure sur un véhicule",
    _champ("Service", "Modification majeure")
    + _champ("Documents demandés", "- Demande écrite<br/>- Carte grise")
    + _champ("Délai d’obtention du service", "Immédiat")
    + _champ("Tarifs", "Aucun"),
    "https://transport.khadamet.gov.tn/PortailTN.Guichet/workflow_url?IDORG=ATTT",
)}
{_bloc("Horaires des navettes", _champ("Service", "Consultation") + _champ("Documents demandés", "Aucun"),
       "https://www.transtu.tn/")}
<details class="e-n-accordion-item"><summary>Bloc sans fiche</summary><p>Aucun service disponible</p></details>
</body></html>"""


def test_extraire_une_fiche_par_bloc_avec_ses_champs_et_ses_boutons():
    fiches = extraire_page(PAGE, URL)
    assert [f.titre for f in fiches] == ["Demande d’effectuer une modification majeure sur un véhicule", "Horaires des navettes"]
    f = fiches[0]
    assert f.ministere == "transport"
    assert f.pieces() == ["Demande écrite", "Carte grise"]
    assert f.champ("delai") == "Immédiat"
    assert f.champ("tarifs") == ""  # « Aucun » compte pour vide
    assert f.service_en_ligne().startswith("https://transport.khadamet.gov.tn/")  # pas le bouton d'en-tête du site
    assert fiches[1].pieces() == []
    assert fiches[1].service_en_ligne() == ""  # simple page d'accueil


def test_page_sans_ministere_et_dedoublonnage():
    vie = extraire_page(PAGE, "https://services.gov.tn/services-selon-les-evenements-de-la-vie/")
    assert all(f.ministere == "" for f in vie)
    gardees = dedoublonner(vie + extraire_page(PAGE, URL))
    assert len(gardees) == 2
    assert all(f.page == URL for f in gardees)  # la page ministère l'emporte


def test_collecter_lit_la_liste_des_pages_puis_chaque_page():
    class Client:
        def lire(self, url, params=None):
            if params:
                return json.dumps([{"link": URL}, {"link": "https://ailleurs.tn/"}]).encode()
            return PAGE.encode()

    assert len(collecter(Client())) == 2


def _fs(titre: str, ministere: str = "transport") -> FicheServices:
    return FicheServices(titre=titre, page=URL, ministere=ministere, champs={"service": titre})


def test_rapprocher_dans_le_meme_ministere_au_dessus_du_seuil():
    fiches = [_fs("A"), _fs("B"), _fs("C", ministere=""), _fs("D")]
    vecteurs = [[1.0, 0.0], [0.9, 0.436], [1.0, 0.0], [0.0, 1.0]]
    dalil = [
        ("dalil:1", "أ", "Ministère du Transport", [1.0, 0.0]),
        ("dalil:2", "ب", "Ministère des Finances", [0.0, 1.0]),
    ]
    propositions, sans = rapprocher(fiches, vecteurs, dalil)
    # A et B visent dalil:1 : seule la meilleure (A) est proposée. C n'a pas de ministère, D est sous le seuil.
    assert [(p.titre_fr, p.dalil) for p in propositions] == [("A", "dalil:1")]
    assert {f.titre for f in sans} == {"B", "C", "D"}


def test_les_decisions_relues_survivent_a_une_nouvelle_proposition(tmp_path):
    relue = Proposition("Titre", URL, "dalil:1", "ت", 0.8, "https://khadamet.gov.tn/x", "rejete")
    ecrire([relue], tmp_path / "p.yaml")
    anciennes = charger(tmp_path / "p.yaml")
    nouvelles = fusionner_decisions([Proposition("titre", URL, "dalil:1", "ت", 0.81, "https://autre")], anciennes)
    assert (nouvelles[0].statut, nouvelles[0].service_en_ligne) == ("rejete", "https://khadamet.gov.tn/x")
    autre = fusionner_decisions([Proposition("Titre", URL, "dalil:2", "ت", 0.81)], anciennes)
    assert autre[0].statut == "a_valider"  # autre fiche Dalil : à relire


def test_charger_refuse_un_statut_inconnu(tmp_path):
    (tmp_path / "p.yaml").write_text(
        f"- {{titre_fr: T, page: '{URL}', dalil: 'dalil:1', statut: ok}}\n", encoding="utf-8"
    )
    with pytest.raises(PropositionsInvalides, match="statut"):
        charger(tmp_path / "p.yaml")


def _dalil(id_: str) -> Fiche:
    return Fiche(
        id=id_, source="dalil", source_url=f"https://www.dalil.gov.tn/{id_}", title_ar="ت",
        sections_ar=Sections(documents=["و"]), fetched_at=0,
    )


def test_appliquer_seulement_les_propositions_valides():
    fiches = [_dalil("dalil:1"), _dalil("dalil:2")]
    n = appliquer(fiches, [
        Proposition("Titre FR", URL, "dalil:1", "ت", 0.8, "https://khadamet.gov.tn/x", "valide"),
        Proposition("Autre", URL, "dalil:2", "ت", 0.8, "", "rejete"),
    ])
    assert n == 1
    assert (fiches[0].title_fr, fiches[0].online_service_url) == ("Titre FR", "https://khadamet.gov.tn/x")
    assert fiches[0].sources == ["https://www.dalil.gov.tn/dalil:1", URL]
    assert fiches[1].title_fr == "" and fiches[1].sources == ["https://www.dalil.gov.tn/dalil:2"]
    assert json.loads(json.dumps(fiches[0].sources))  # reste sérialisable


def test_appliquer_refuse_une_fiche_dalil_absente():
    with pytest.raises(PropositionsInvalides, match="absentes"):
        appliquer([_dalil("dalil:1")], [Proposition("T", URL, "dalil:9", "ت", 0.8, "", "valide")])
