import json
import math
import sqlite3

import pytest

from kifesh_seeder import base, evaluation, vecteurs
from kifesh_seeder.modele import Fiche, Sections


def test_consignes_identiques_a_l_app():
    # Mêmes chaînes que app/.../llm/Consignes.kt (ConsignesTest).
    assert vecteurs.consigne_fiche("  جواز سفر ", " وزارة ") == "title: جواز سفر | text: وزارة"
    assert vecteurs.consigne_fiche("", "x") == "title: none | text: x"
    assert vecteurs.consigne_question(" نحب باسبور ") == "task: search result | query: نحب باسبور"


def test_texte_fiche_titre_ministere_et_premieres_pieces():
    pieces = [f"وثيقة {i}" for i in range(8)]
    titre, texte = vecteurs.texte_fiche("جواز سفر", "Passeport", "وزارة الداخلية", pieces)
    assert titre == "جواز سفر"
    assert texte == "Passeport ; وزارة الداخلية ; " + " ; ".join(pieces[: vecteurs.DOCUMENTS_MAX])
    assert vecteurs.texte_fiche("ت", None, None, []) == ("ت", "")


def test_couper_renormalise_et_octets_petit_boutistes():
    v = vecteurs.normaliser([3.0, 4.0, 12.0])
    assert math.isclose(sum(x * x for x in v), 1.0)
    assert vecteurs.couper([3.0, 4.0, 12.0], 2) == pytest.approx([0.6, 0.8])
    octets = vecteurs.en_octets([1.0, -0.5])
    assert octets == b"\x00\x00\x80\x3f\x00\x00\x00\xbf"
    assert vecteurs.depuis_octets(octets) == [1.0, -0.5]
    with pytest.raises(vecteurs.ErreurModele):
        vecteurs.normaliser([0.0, 0.0])


def _faux_modele(texte: str) -> list[float]:
    """Vecteur déterministe de dimension complète, tiré du texte."""
    graine = sum(texte.encode("utf-8"))
    return vecteurs.normaliser([math.sin(graine + i) for i in range(vecteurs.DIMENSION_COMPLETE)])


def test_cache_ne_recalcule_pas(tmp_path):
    cache = vecteurs.Cache(tmp_path / "v.sqlite", vecteurs.EMBEDDINGGEMMA)
    appels = []

    def calculer(t):
        appels.append(t)
        return _faux_modele(t)

    a = cache.vecteur("texte", calculer)
    b = cache.vecteur("texte", calculer)
    assert appels == ["texte"] and cache.calcules == 1
    assert b == pytest.approx(a, abs=1e-6)  # relu en float32
    cache.fermer()


def test_remplir_la_table_embeddings(tmp_path):
    chemin = tmp_path / "kifesh.db"
    fiche = Fiche(
        id="interieur:02-1",
        source="interieur",
        source_url="https://x.tn/p",
        title_ar="الحصول على جواز سفر",
        sections_ar=Sections(documents=["نسخة من بطاقة التعريف"]),
        fetched_at=1,
        ministry_ar="وزارة الداخلية",
    )
    base.ecrire(chemin, [fiche], [], {"seed_date": "2026-12-03"})
    presentes = []

    def calculer(t):
        presentes.append(t)
        return _faux_modele(t)

    cache = vecteurs.Cache(tmp_path / "v.sqlite", vecteurs.EMBEDDINGGEMMA)
    assert vecteurs.remplir(chemin, calculer, cache) == 1
    assert presentes == ["title: الحصول على جواز سفر | text: وزارة الداخلية ; نسخة من بطاقة التعريف"]
    c = sqlite3.connect(chemin)
    fiche_id, modele, dim, blob = c.execute("SELECT * FROM embeddings").fetchone()
    assert (fiche_id, modele, dim) == ("interieur:02-1", vecteurs.EMBEDDINGGEMMA.identifiant, vecteurs.DIMENSION)
    v = vecteurs.depuis_octets(blob)
    assert len(v) == vecteurs.DIMENSION and math.isclose(sum(x * x for x in v), 1.0, rel_tol=1e-5)
    assert dict(c.execute("SELECT key, value FROM meta"))["embeddings_model"] == vecteurs.EMBEDDINGGEMMA.identifiant


def test_fiche_trop_longue_garde_moins_de_pieces(tmp_path):
    chemin = tmp_path / "kifesh.db"
    fiche = Fiche(
        id="interieur:02-1",
        source="interieur",
        source_url="https://x.tn/p",
        title_ar="جواز سفر",
        sections_ar=Sections(documents=[f"وثيقة رقم {i}" for i in range(5)]),
        fetched_at=1,
    )
    base.ecrire(chemin, [fiche], [], {"seed_date": "2026-12-03"})
    presentes = []

    def calculer(t):  # « contexte » de deux pièces au plus
        if t.count("وثيقة") > 2:
            raise vecteurs.TexteTropLong(t)
        presentes.append(t)
        return _faux_modele(t)

    vecteurs.remplir(chemin, calculer, vecteurs.Cache(tmp_path / "v.sqlite", vecteurs.EMBEDDINGGEMMA))
    assert presentes == ["title: جواز سفر | text: وثيقة رقم 0 ; وثيقة رقم 1"]
    assert sqlite3.connect(chemin).execute("SELECT count(*) FROM embeddings").fetchone()[0] == 1


def test_vecteurs_des_questions_a_jour():
    # Sinon : lancer `kifesh-evaluation --vecteurs` et versionner l'export.
    export = json.loads(evaluation.EXPORT_VECTEURS.read_text(encoding="utf-8"))
    assert export["modele"] == vecteurs.EMBEDDINGGEMMA.identifiant
    assert set(export["vecteurs"]) == {q.q for q in evaluation.charger().questions}
