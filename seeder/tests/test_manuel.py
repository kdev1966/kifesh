import textwrap

import pytest

from kifesh_seeder import manuel
from kifesh_seeder.modele import Fiche, Sections

FICHE = """
id: extrait-de-naissance
titre: { ar: "مضمون ولادة", fr: "Extrait de naissance" }
audience: tunisie
sections:
  ar: { documents: ["بطاقة التعريف"], lieu: "البلدية", frais: "" }
  fr: { documents: ["Carte d'identité"], lieu: "Municipalité" }
service_en_ligne: https://www.e-bawaba.tn
sources:
  - { url: "https://www.example.gov.tn/a", titre: "A", consulte_le: 2026-12-02 }
  - { url: "https://www.example.gov.tn/b", titre: "B", consulte_le: 2026-12-02 }
"""
RELUE = "relu_par: Relecteur\nrelu_le: 2026-12-03\n"
NOTE = """
note_pour: [interieur:01-1]
note: { ar: "15 سنة", fr: "Dès 15 ans" }
service_en_ligne: https://www.example.gov.tn/rdv
sources: [ { url: "https://www.example.gov.tn/loi", titre: "Loi", consulte_le: 2026-12-02 } ]
"""


def _ecrire(dossier, nom, contenu):
    (dossier / nom).write_text(textwrap.dedent(contenu), encoding="utf-8")


def test_fiche_relue_livree(tmp_path):
    _ecrire(tmp_path, "extrait-de-naissance.yaml", FICHE + RELUE)
    resultat = manuel.charger(tmp_path, fetched_at=1)
    (fiche,) = resultat.fiches
    assert fiche.id == "manuel:extrait-de-naissance"
    assert fiche.source_url == "https://www.example.gov.tn/a"
    assert fiche.sources == ["https://www.example.gov.tn/a", "https://www.example.gov.tn/b"]
    assert fiche.online_service_url == "https://www.e-bawaba.tn"
    assert fiche.sections_fr.lieu == "Municipalité"
    assert fiche.content_date == 1796256000  # 03/12/2026, date de relecture
    assert resultat.a_relire == []


def test_fiche_non_relue_mise_de_cote(tmp_path):
    _ecrire(tmp_path, "extrait-de-naissance.yaml", FICHE)
    resultat = manuel.charger(tmp_path, fetched_at=1)
    assert resultat.fiches == [] and resultat.a_relire == ["extrait-de-naissance.yaml"]


def test_fiche_non_relue_quand_meme_validee(tmp_path):
    _ecrire(tmp_path, "extrait-de-naissance.yaml", FICHE.replace("https://www.example.gov.tn/a", "http://x"))
    with pytest.raises(manuel.FicheInvalide, match="URL https"):
        manuel.charger(tmp_path, fetched_at=1)


@pytest.mark.parametrize(
    ("avant", "apres", "message"),
    [
        ("sources:", "autre:", "aucune source"),
        ("id: extrait-de-naissance", "id: autre", "différent du nom du fichier"),
        ("lieu:", "adresse:", "sections inconnues"),
        ("audience: tunisie", "audience: partout", "audience"),
        ('documents: ["بطاقة التعريف"]', 'documents: "بطاقة"', "doit être une liste"),
    ],
)
def test_fiche_invalide(tmp_path, avant, apres, message):
    _ecrire(tmp_path, "extrait-de-naissance.yaml", FICHE.replace(avant, apres, 1) + RELUE)
    with pytest.raises(manuel.FicheInvalide, match=message):
        manuel.charger(tmp_path, fetched_at=1)


def _fiche(ident, url=""):
    return Fiche(ident, "interieur", "https://x.tn", "عنوان", Sections(documents=["د"]), 1, online_service_url=url)


def test_note_appliquee_avec_sa_source(tmp_path):
    _ecrire(tmp_path, "note-cin.yaml", NOTE + RELUE)
    resultat = manuel.charger(tmp_path, fetched_at=1)
    fiches = [_fiche("interieur:01-1"), _fiche("interieur:01-2")]
    manuel.appliquer_notes(fiches, resultat.notes)
    assert fiches[0].update_note_ar == "15 سنة\nhttps://www.example.gov.tn/loi"
    assert fiches[0].update_note_fr.startswith("Dès 15 ans")
    assert fiches[0].online_service_url == "https://www.example.gov.tn/rdv"
    assert fiches[1].update_note_ar == ""


def test_note_pour_fiche_inconnue(tmp_path):
    _ecrire(tmp_path, "note-cin.yaml", NOTE + RELUE)
    resultat = manuel.charger(tmp_path, fetched_at=1)
    with pytest.raises(manuel.FicheInvalide, match="n'existe pas"):
        manuel.appliquer_notes([_fiche("interieur:02-1")], resultat.notes)
