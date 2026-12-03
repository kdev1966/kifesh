import json
import sqlite3
from collections import Counter

import pytest

from kifesh_seeder import alias, base, rapport
from kifesh_seeder.modele import Fiche, Sections
from kifesh_seeder.normalisation import normaliser_arabe


def _fiche(ident="interieur:02-1", **autres):
    valeurs = {
        "id": ident,
        "source": ident.split(":")[0],
        "source_url": "https://x.tn/p",
        "title_ar": "الحصول على جواز سفر",
        "title_fr": "Obtention d'un passeport",
        "sections_ar": Sections(documents=["نسخة من بطاقة التعريف"]),
        "fetched_at": 1,
    }
    valeurs.update(autres)
    return Fiche(**valeurs)


def test_alias_normalises_selon_la_langue(tmp_path):
    chemin = tmp_path / "alias.yaml"
    chemin.write_text("interieur:02-1:\n  darija: [الباسبور]\n  fr: [Passeport  Biométrique]\n", encoding="utf-8")
    darija, francais = alias.charger(chemin)
    assert darija.norm == normaliser_arabe("الباسبور") and darija.lang == "darija"
    assert francais.texte == "Passeport Biométrique" and francais.norm == "passeport biometrique"


def test_alias_langue_inconnue(tmp_path):
    chemin = tmp_path / "alias.yaml"
    chemin.write_text("interieur:02-1:\n  en: [passport]\n", encoding="utf-8")
    with pytest.raises(alias.AliasInvalide, match="langue « en »"):
        alias.charger(chemin)


def test_sans_fichier_aucun_alias(tmp_path):
    assert alias.charger(tmp_path / "absent.yaml") == []


def test_ecrire_la_base(tmp_path):
    chemin = tmp_path / "kifesh.db"
    les_alias = [alias.Alias("interieur:02-1", "الباسبور", normaliser_arabe("الباسبور"), "darija")]
    base.ecrire(chemin, [_fiche()], les_alias, {"seed_date": "2026-12-02"})
    c = sqlite3.connect(chemin)
    assert c.execute("PRAGMA user_version").fetchone()[0] == base.DB_VERSION
    ligne = c.execute("SELECT sources, sections_ar, audience, content_hash FROM procedures").fetchone()
    assert json.loads(ligne[0]) == ["https://x.tn/p"]
    assert json.loads(ligne[1])["documents"] == ["نسخة من بطاقة التعريف"]
    assert ligne[2] == "tous" and len(ligne[3]) == 64
    # titre, alias et pièces sont indexés, en arabe comme en français
    for mot in ("الباسبور", "passeport", "بطاقه"):
        assert c.execute("SELECT procedure_id FROM procedures_fts WHERE text_norm MATCH ?", (mot,)).fetchall() == [
            ("interieur:02-1",)
        ]
    assert dict(c.execute("SELECT key, value FROM meta"))["seed_date"] == "2026-12-02"
    assert not chemin.with_suffix(".tmp").exists()


def test_alias_orphelin_refuse(tmp_path):
    les_alias = [alias.Alias("interieur:99-1", "x", "x", "fr")]
    with pytest.raises(ValueError, match="interieur:99-1"):
        base.ecrire(tmp_path / "kifesh.db", [_fiche()], les_alias, {})


def test_empreinte_stable_et_sensible_au_contenu():
    assert _fiche().content_hash() == _fiche(fetched_at=99).content_hash()
    assert _fiche().content_hash() != _fiche(sections_ar=Sections(documents=["autre"])).content_hash()


def test_baisse_de_plus_de_10_pourcent():
    precedent = {f"dalil:{i}": "h" for i in range(100)} | {"interieur:01-1": "h"}
    assert rapport.baisses(Counter(dalil=90, interieur=1), precedent) == []
    assert rapport.baisses(Counter(dalil=89, interieur=1), precedent) == [
        "dalil : 89 fiches contre 100 la fois précédente"
    ]


def test_ecarts():
    assert rapport.ecarts({"a": "1", "b": "2", "c": "3"}, {"b": "2", "c": "x", "d": "4"}) == (["a"], ["d"], ["c"])
