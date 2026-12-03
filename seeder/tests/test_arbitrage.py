import pytest

from kifesh_seeder import arbitrage
from kifesh_seeder.arbitrage import Fiche, Issue

FICHES = [
    Fiche("interieur:02-1", "جواز سفر", "Passeport", "وزارة الداخلية"),
    Fiche("interieur:02-5", "نظير جواز سفر", None, None),
]


def _issue(ids, attendu=("interieur:02-1",), evident=False, clarification=False):
    return Issue(1, "باسبور", "darija", tuple(attendu), tuple(ids), evident, clarification)


def test_consigne_numerote_les_candidates_au_format_gemma():
    texte = arbitrage.consigne(" باسبور ", FICHES, cas_possible=False)
    assert texte.startswith("<start_of_turn>user\n") and texte.endswith("<end_of_turn>\n<start_of_turn>model\n")
    assert "Question: باسبور\n" in texte
    assert "1. جواز سفر (Passeport) — وزارة الداخلية\n2. نظير جواز سفر\n" in texte
    assert "NONE" in texte and "CASE" not in texte
    assert "CASE if" in arbitrage.consigne("باسبور", FICHES, cas_possible=True)


def test_grammaire_fermee():
    assert arbitrage.grammaire(2, False) == 'root ::= "1" | "2" | "NONE"\n'
    assert arbitrage.grammaire(3, True) == 'root ::= "1" | "2" | "3" | "NONE" | "CASE"\n'


def test_lire_la_reponse():
    ids = ["a", "b"]
    assert arbitrage.lire("2", ids) == ("fiche", "b")
    assert arbitrage.lire("NONE", ids) == ("aucune", None)
    assert arbitrage.lire("CASE", ids) == ("cas", None)
    for hors in ("3", "0", "oui"):
        with pytest.raises(ValueError):
            arbitrage.lire(hors, ids)


def test_appliquer_remonte_ou_ouvre():
    issue = _issue(["interieur:02-5", "interieur:02-1"], clarification=True)
    assert not issue.premier
    remonte = arbitrage.appliquer(issue, ("fiche", "interieur:02-1"), ouvrir=False)
    assert remonte.ids == ("interieur:02-1", "interieur:02-5") and remonte.premier and not remonte.evident
    ouvre = arbitrage.appliquer(issue, ("fiche", "interieur:02-1"), ouvrir=True)
    assert ouvre.ouverture_juste and not ouvre.clarification
    assert arbitrage.appliquer(issue, ("aucune", None), ouvrir=True) == issue
    assert arbitrage.appliquer(_issue(["a", "b"]), ("cas", None), ouvrir=True).clarification


def test_seules_les_questions_ambigues_sont_arbitrees():
    assert arbitrage.a_arbitrer(_issue(["a", "b"]))
    assert not arbitrage.a_arbitrer(_issue(["a", "b"], evident=True))
    assert not arbitrage.a_arbitrer(_issue(["a"]))


def test_arbitrer_et_score_avec_un_faux_modele():
    issues = [_issue(["interieur:02-5", "interieur:02-1"]), _issue(["interieur:02-1"], evident=True)]
    issues[1] = Issue(2, "x", "fr", ("interieur:02-1",), ("interieur:02-1",), True, False)
    fiches = {f.id: f for f in FICHES}
    vues = []

    def repondre(invite, regles):
        vues.append(regles)
        return "2"

    decisions = arbitrage.arbitrer(issues, {1: False, 2: False}, fiches, repondre)
    assert decisions == {1: ("fiche", "interieur:02-1")} and len(vues) == 1
    apres = [arbitrage.appliquer(i, decisions[i.numero], True) if i.numero in decisions else i for i in issues]
    assert arbitrage.resume(issues)["premiere_place"] == 0.5
    assert arbitrage.resume(apres)["ouverture_juste"] == 1.0


def test_cache_ne_rappelle_pas_le_modele(tmp_path):
    cache = arbitrage.Cache(tmp_path / "a.json")
    appels = []
    assert cache.reponse("i", "r", lambda i, r: appels.append(i) or "1") == "1"
    cache.ecrire()
    relu = arbitrage.Cache(tmp_path / "a.json")
    assert relu.reponse("i", "r", lambda i, r: appels.append(i) or "2") == "1" and appels == ["i"]
