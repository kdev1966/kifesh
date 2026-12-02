import pytest

from kifesh_seeder import dalil
from kifesh_seeder.reseau import ErreurSource


def _brute(**autres):
    fiche = {
        "uuid": "u-1",
        "legal_name_ar": " شهادة   في الجنسية ",
        "publication_date": 1793026483994,
        "procedure_fee": False,
        "procedure_processing_deadline": "حينية",
        "ministry": [{"label": "وزارة العدل  "}],
        "structure": [{"label": "المحكمة"}, {"label": "المحكمة"}],
        "necessary_condition": [{"procedure_necessary_condition": "أن يكون تونسيا"}],
        "required_document": [{"procedure_required_document": "مطلب"}, {"procedure_required_document": " "}],
        "completion_stage": [
            {"procedure_completion_stage": "الثانية", "display_order": 2},
            {"procedure_completion_stage": "الأولى", "display_order": 1},
        ],
        "legal_reference": [{"procedure_legal_reference": "قانون", "display_order": 1}],
        "rel_structure_receiving": [{"receiving_structure": [{"label": f"مكتب {i}"}]} for i in range(5)],
    }
    fiche.update(autres)
    return fiche


def test_lire_fiche():
    fiche = dalil.lire_fiche(_brute(), "Ministère de la Justice", fetched_at=7)
    assert fiche.id == "dalil:u-1"
    assert fiche.source_url == "https://dalil.gov.tn/frontoffice/map/procedure/u-1"
    assert fiche.title_ar == "شهادة في الجنسية"
    assert fiche.ministry_ar == "وزارة العدل"
    assert fiche.structure_ar == "المحكمة"
    assert fiche.sections_ar.documents == ["مطلب"]
    assert fiche.sections_ar.etapes == ["الأولى", "الثانية"]
    assert fiche.sections_ar.frais == "مجانية"
    assert fiche.sections_ar.lieu == "مكتب 0، مكتب 1، مكتب 2 …"
    assert fiche.content_date == 1793026483
    assert fiche.audience == "tous"


@pytest.mark.parametrize(
    ("payante", "montant", "frais", "valeur"),
    [(True, "12.5", "12.5 دينار", 12.5), (True, None, "بمقابل", None), (None, None, "", None)],
)
def test_frais(payante, montant, frais, valeur):
    fiche = dalil.lire_fiche(_brute(procedure_fee=payante, fee_amount=montant), "M", fetched_at=1)
    assert (fiche.sections_ar.frais, fiche.fee_amount) == (frais, valeur)


def test_fiches_consulaires_pour_l_etranger():
    ministere = "Ministère des Affaires étrangères, de la Migration et des Tunisiens à l’étranger"
    assert dalil.lire_fiche(_brute(), ministere, fetched_at=1).audience == "etranger"


def test_fiche_sans_titre_refusee():
    with pytest.raises(ValueError, match="titre arabe"):
        dalil.lire_fiche(_brute(legal_name_ar=""), "M", fetched_at=1)


def _ministeres(*noms):
    return [{"ministry_name_ar": n, "ministry_name_fr": n, "published_procedure_count": 1} for n in noms] + [
        {"ministry_name_ar": "فارغة", "ministry_name_fr": "Vide", "published_procedure_count": 0}
    ]


def test_collecte_ecarte_doublons_et_garde_les_rejets(faux_client):
    client = faux_client(
        {
            dalil.REQUETES["ministeres"]: _ministeres("أ", "ب"),
            "أ": {"data": [_brute(), _brute(uuid="u-2", legal_name_ar="")], "hasNext": False},
            "ب": {"data": [_brute()], "hasNext": False},
        }
    )
    collecte = dalil.collecter(client, fetched_at=1)
    assert [f.id for f in collecte.fiches] == ["dalil:u-1"]
    assert collecte.doublons == 1
    assert len(collecte.rejets) == 1 and collecte.rejets[0].startswith("u-2")
    assert collecte.annonces == 2
    assert len(client.appels) == 3  # le ministère sans fiche n'est pas appelé


def test_collecte_paginee_echoue(faux_client):
    client = faux_client({dalil.REQUETES["ministeres"]: _ministeres("أ"), "أ": {"data": [], "hasNext": True}})
    with pytest.raises(ErreurSource, match="paginé"):
        dalil.collecter(client, fetched_at=1)


def test_format_des_ministeres_change(faux_client):
    client = faux_client({dalil.REQUETES["ministeres"]: {"erreur": "x"}})
    with pytest.raises(ErreurSource, match="changé de format"):
        dalil.collecter(client, fetched_at=1)
