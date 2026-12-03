from pathlib import Path

import pytest

from kifesh_seeder import evaluation


def test_le_jeu_est_valide_et_assez_grand():
    jeu = evaluation.charger()
    assert len(jeu.questions) >= evaluation.MINIMUM
    assert {q.langue for q in jeu.questions} == set(evaluation.LANGUES)
    assert any(not q.attendu for q in jeu.questions)  # des questions hors sujet
    assert any(q.lieu == "etranger" for q in jeu.questions)


def test_l_export_de_l_app_est_a_jour():
    # Sinon : lancer `kifesh-evaluation` et versionner l'export.
    assert evaluation.EXPORT.read_text(encoding="utf-8") == evaluation.contenu_export(evaluation.charger())


def test_jeu_refuse_langue_inconnue_et_doublon(tmp_path: Path):
    questions = "".join(f'  - {{ q: "question {i}", langue: fr, attendu: [interieur:01-1] }}\n' for i in range(100))
    (tmp_path / "ok.yaml").write_text("questions:\n" + questions, encoding="utf-8")
    assert len(evaluation.charger(tmp_path / "ok.yaml").questions) == 100

    (tmp_path / "langue.yaml").write_text(
        "questions:\n" + questions + '  - { q: "x", langue: kabyle, attendu: [] }\n', encoding="utf-8"
    )
    with pytest.raises(evaluation.JeuInvalide, match="langue"):
        evaluation.charger(tmp_path / "langue.yaml")

    (tmp_path / "double.yaml").write_text(
        "questions:\n" + questions + '  - { q: "question 1", langue: fr, attendu: [] }\n', encoding="utf-8"
    )
    with pytest.raises(evaluation.JeuInvalide, match="double"):
        evaluation.charger(tmp_path / "double.yaml")


def test_jeu_trop_petit(tmp_path: Path):
    (tmp_path / "petit.yaml").write_text('questions:\n  - { q: "a", langue: fr, attendu: [] }\n', encoding="utf-8")
    with pytest.raises(evaluation.JeuInvalide, match="au moins"):
        evaluation.charger(tmp_path / "petit.yaml")


def test_darija_sans_marqueur_signalee():
    jeu = evaluation.Jeu(
        [
            evaluation.Question(1, "كيفاش نخرج الباسبور", "darija", "tunisie", ("interieur:02-1",)),
            evaluation.Question(2, "بطاقة التعريف الوطنية", "darija", "tunisie", ("interieur:01-1",)),
        ],
        "",
        "",
    )
    assert [q.numero for q in evaluation.sans_marqueur(jeu)] == [2]
