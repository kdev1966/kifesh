from kifesh_seeder import cas_normalisation


def test_le_fichier_de_cas_de_l_app_est_a_jour():
    # Sinon : lancer `kifesh-cas-normalisation` et versionner le fichier.
    assert cas_normalisation.SORTIE.read_text(encoding="utf-8") == cas_normalisation.contenu()


def test_les_cas_couvrent_les_alias_et_l_arabizi():
    cas = cas_normalisation.cas()
    assert len(cas) > 100
    assert any(c["entree"] == "kifech n5arej bta9a" and len(c["variantes"]) == 2 for c in cas)
