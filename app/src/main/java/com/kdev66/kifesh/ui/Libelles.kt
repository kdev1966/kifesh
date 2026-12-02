package com.kdev66.kifesh.ui

/**
 * Libellés d'une fiche, dans la langue de son contenu (pas celle du téléphone) : une fiche en arabe garde des titres
 * de section en arabe, même si le téléphone est en français.
 */
data class Libelles(
    val conditions: String,
    val documents: String,
    val etapes: String,
    val lieu: String,
    val delai: String,
    val frais: String,
    val textesDeLoi: String,
    val note: String,
    val enLigne: String,
    val source: String,
    val autresSources: String,
    val dateContenu: String,
    val dateCollecte: String,
    val avertissement: String,
    val audienceTunisie: String,
    val audienceEtranger: String,
    val audienceTous: String,
) {
    fun audience(code: String) = when (code) {
        "tunisie" -> audienceTunisie
        "etranger" -> audienceEtranger
        else -> audienceTous
    }

    companion object {
        val AR = Libelles(
            conditions = "الشروط",
            documents = "الوثائق المطلوبة",
            etapes = "المراحل",
            lieu = "مكان إيداع الملف",
            delai = "الآجال",
            frais = "المعاليم",
            textesDeLoi = "النصوص القانونية",
            note = "ملاحظة تحيين (ليست من نص المصدر)",
            enLigne = "القيام بالإجراء عن بعد",
            source = "المصدر",
            autresSources = "مصادر أخرى",
            dateContenu = "تاريخ المحتوى",
            dateCollecte = "تاريخ الجمع",
            avertissement = "تطبيقة غير حكومية. التوجيه الآلي قد يخطئ: تثبّت دائما من الصفحة الرسمية.",
            audienceTunisie = "داخل تونس",
            audienceEtranger = "بالخارج",
            audienceTous = "للجميع",
        )

        val FR = Libelles(
            conditions = "Conditions",
            documents = "Pièces à fournir",
            etapes = "Étapes",
            lieu = "Lieu de dépôt",
            delai = "Délai",
            frais = "Frais",
            textesDeLoi = "Textes de loi",
            note = "Note de mise à jour (ne fait pas partie du texte de la source)",
            enLigne = "Faire en ligne",
            source = "Source",
            autresSources = "Autres sources",
            dateContenu = "Date du contenu",
            dateCollecte = "Date de collecte",
            avertissement = "Application non gouvernementale. L'orientation automatique peut se tromper : " +
                "vérifiez toujours sur la page officielle.",
            audienceTunisie = "En Tunisie",
            audienceEtranger = "À l'étranger",
            audienceTous = "Tous publics",
        )
    }
}
