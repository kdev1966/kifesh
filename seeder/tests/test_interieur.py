import pytest

from kifesh_seeder.interieur import apparier, extraire_page
from kifesh_seeder.reseau import ErreurSource

PAGE_AR = """<html><body><div data-role="collapsible-set">
<!--<div data-role="collapsible" data-collapsed="false">-->
<div data-role="collapsible"><h3>أول مرة أو تجديد</h3>
<h4>الحصول على جواز سفر بالنسبة للمقيمين بالتراب التونسي</h4><hr/>
<div class="alert alert-info">شروط الانتفاع بالخدمة</div>
<p>أن يكون الراغب في الجواز :</p>
<ul><li> حاملا للجنسية التونسية،</li></ul>
<div class="alert alert-info">الوثائق المطلوبة</div>
<ol><li> صور شمسية :</li><ul><li> خلفية بيضاء</li><li> 3.5/4.5 صم</li></ul><li> وصل خلاص</li></ol>
<div class="alert alert-info">مكان إيداع الملف</div><ul><li> مركز الأمن</li></ul>
<div class="alert alert-info">الآجال</div><ul><li> خلال 15 يوما</li></ul>
<h4>الحصول على جواز سفر بالنسبة للمقيمين بالخارج.</h4><hr/>
<div class="alert alert-info">الوثائق المطلوبة</div><ol><li> ما يفيد الإقامة</li></ol>
<div class="alert alert-info">مكان إيداع الملف</div><ul><li> السفارة أو القنصلية</li></ul>
</div></div></body></html>"""

PAGE_FR = """<html><body><div data-role="collapsible"><h3>Première fois</h3>
<h4>Obtention d'un passeport en Tunisie.</h4>
<div class="alert alert-info">Pièces à fournir</div><ol><li> Photos</li></ol>
<h4>Obtention d'un passeport à l'étranger.</h4>
<div class="alert alert-info">Pièces à fournir</div><ol><li> Preuve de résidence</li></ol>
<div class="alert alert-info">Délais</div><ul><li> 15 jours</li></ul>
</div></body></html>"""


def test_un_h4_par_fiche_et_sous_listes_rattachees():
    fiches = extraire_page(PAGE_AR)
    assert [f.titre for f in fiches] == [
        "الحصول على جواز سفر بالنسبة للمقيمين بالتراب التونسي",
        "الحصول على جواز سفر بالنسبة للمقيمين بالخارج",
    ]
    premiere = fiches[0]
    assert premiere.cas == "أول مرة أو تجديد"
    assert premiere.sections["conditions"] == ["أن يكون الراغب في الجواز :", "حاملا للجنسية التونسية"]
    assert premiere.sections["documents"] == ["صور شمسية :\n- خلفية بيضاء\n- 3.5/4.5 صم", "وصل خلاص"]
    assert premiere.sections["delai"] == ["خلال 15 يوما"]


def test_appariement_et_audience():
    fiches = apparier("02", extraire_page(PAGE_AR), extraire_page(PAGE_FR), fetched_at=1)
    assert [f.id for f in fiches] == ["interieur:02-1", "interieur:02-2"]
    assert [f.audience for f in fiches] == ["tunisie", "etranger"]
    assert fiches[0].title_fr == "Obtention d'un passeport en Tunisie"
    assert fiches[0].sections_ar.lieu == "مركز الأمن"
    assert fiches[1].sections_fr.delai == "15 jours"
    assert fiches[0].source_url.endswith("/wap/ar/docs/demarches/02.html")


def test_nombre_de_fiches_different_entre_langues():
    with pytest.raises(ErreurSource, match="2 fiches en arabe, 1 en français"):
        apparier("02", extraire_page(PAGE_AR), extraire_page(PAGE_FR)[:1], fetched_at=1)


def test_intitule_inconnu_echoue():
    page = PAGE_FR.replace("Délais", "Tarifs")
    with pytest.raises(ErreurSource, match="intitulé de section inconnu"):
        extraire_page(page)


def test_page_sans_fiche_echoue():
    with pytest.raises(ErreurSource, match="aucune fiche"):
        extraire_page("<html><body><p>Maintenance</p></body></html>")
