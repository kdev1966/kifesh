from kifesh_seeder.normalisation import normaliser_arabe, normaliser_francais, texte_fts, variantes_question


def test_arabe_unifie_les_variantes():
    assert normaliser_arabe("إستمارة") == normaliser_arabe("استمارة")
    assert normaliser_arabe("بطاقة") == "بطاقه"


def test_arabe_retire_diacritiques_et_tatwil():
    assert normaliser_arabe("جَوَازُ الســفر") == "جواز السفر"


def test_arabe_garde_le_dialecte():
    assert normaliser_arabe("قداش") == "قداش"
    assert "ڥ" in normaliser_arabe("ڥيلا")  # seul ڨ est unifié (avec ق)


def test_francais_sans_accents():
    assert normaliser_francais("  Carte d'IDENTITÉ   nationale ") == "carte d'identite nationale"


def _est_arabe(texte: str) -> bool:
    return any("\u0600" <= c <= "\u06ff" for c in texte)


def test_question_en_arabe_une_seule_variante():
    assert variantes_question("كيفاش نخرج الباسبور") == [normaliser_arabe("كيفاش نخرج الباسبور")]


def test_question_en_arabizi_sans_chiffres_garde_les_deux_lectures():
    # darija-core ne détecte pas cet arabizi (pas de 3/5/7/9) : on garde le français ET la transcription arabe.
    francais, arabe = variantes_question("kifesh nkharej el passeport")
    assert francais == "kifesh nkharej el passeport"
    assert _est_arabe(arabe)


def test_question_en_arabizi_avec_chiffres():
    variantes = variantes_question("kifech n5arej bta9a")
    assert any(_est_arabe(v) for v in variantes)


def test_question_en_francais():
    assert variantes_question("Où renouveler ma carte d'identité ?")[0] == "ou renouveler ma carte d'identite ?"


def test_texte_fts_retire_la_ponctuation_et_normalise_chaque_ecriture():
    from kifesh_seeder.normalisation import texte_fts

    assert texte_fts("بطاقة التعريف، جواز السفر؟ Carte d'IDENTITÉ (CIN)") == (
        "بطاقه التعريف جواز السفر carte d identite cin"
    )


def test_arabe_ramene_le_g_tunisien_a_qaf():
    assert normaliser_arabe("الكارت ڨريز") == normaliser_arabe("الكارت قريز") == "الكارت قريز"
    assert texte_fts("ڨلب") == "قلب"
