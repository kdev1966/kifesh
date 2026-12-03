# Kifesh : politique de confidentialité

Version du 3 décembre 2026, pour Kifesh 0.1.0 (Android, paquet `com.kdev66.kifesh`), distribuée par le kdev Store.

## En bref

Kifesh ne demande aucun compte, ne contient ni publicité ni mesure d'audience, et n'a pas de serveur à elle : vos
questions sont traitées sur votre téléphone. Trois services extérieurs peuvent être contactés, et seulement dans les cas
décrits ci-dessous : le portail public Dalil (dalil.gov.tn), Hugging Face (téléchargement d'un modèle) et le service
vocal de votre téléphone (Google) si vous dictez une question.

## Ce qui reste sur le téléphone

- Les fiches des démarches administratives, livrées avec l'app, et celles que vous ouvrez depuis Dalil (gardées pour
  les relire hors ligne).
- La liste des fiches Dalil que vous avez ouvertes, avec la date d'ouverture, pour les tenir à jour.
- Les questions posées sans connexion Internet, gardées jusqu'au prochain Wi-Fi pour être cherchées sur Dalil.
- La langue de l'app, celle de la dictée, et le lieu choisi (en Tunisie ou à l'étranger).
- Les pièces que vous cochez dans une fiche (« Mes dossiers »).

Rien de tout cela n'est envoyé ailleurs que ce qui est décrit plus bas. Effacer les données de l'app, ou la
désinstaller, supprime tout.

## Ce qui sort du téléphone, et vers qui

**Dalil (dalil.gov.tn), le portail des démarches de l'État tunisien.** Quand une question ne trouve pas de réponse
dans l'app, Kifesh peut la chercher sur Dalil : automatiquement en Wi-Fi, sur un appui de votre part en données
mobiles, et plus tard en Wi-Fi pour une question posée hors ligne. Seuls les mots arabes utiles de la question sont
envoyés (sans les mots courants comme « نحب »), jamais votre nom, votre numéro ou un identifiant de l'appareil. Une
fois par jour, en Wi-Fi seulement, Kifesh demande à Dalil la dernière version des fiches Dalil que vous avez ouvertes
depuis plus de 30 jours, par leur identifiant public. Dalil voit donc l'adresse IP de votre connexion, les mots
cherchés et les fiches mises à jour, comme pour toute visite de son site.

**Hugging Face (huggingface.co).** Si vous l'acceptez, Kifesh télécharge un modèle de recherche par le sens
(EmbeddingGemma, environ 310 Mo), en Wi-Fi par défaut. Hugging Face voit l'adresse IP de votre connexion et le fichier
téléchargé. Rien d'autre n'est envoyé, et le modèle tourne ensuite sur le téléphone, hors ligne.

**Le service vocal du téléphone (Google sur la plupart des appareils).** Quand vous appuyez sur le micro, Kifesh
confie l'écoute au service de reconnaissance vocale d'Android. Ce service peut envoyer votre voix à Google pour la
transcrire ; c'est alors la politique de confidentialité de Google qui s'applique. Kifesh ne reçoit que le texte, et
n'enregistre pas votre voix.

**Le kdev Store**, qui distribue l'app, voit ses téléchargements et ses mises à jour, selon ses propres règles.

## Permissions

| Permission | Pourquoi |
|---|---|
| Internet, état du réseau | chercher sur Dalil, télécharger le modèle, et savoir si la connexion est un Wi-Fi ou des données mobiles |
| Micro (`RECORD_AUDIO`) | dicter une question ; demandée au premier appui sur le micro, jamais avant |
| Notifications, service de premier plan | montrer l'avancement du téléchargement du modèle |
| Maintien en éveil, démarrage du téléphone | tâches de fond d'Android (WorkManager) : relancer en Wi-Fi les recherches en attente et la mise à jour des fiches, même après un redémarrage |

## Les fiches

Kifesh affiche le texte des sources officielles sans le réécrire, avec leur source et leur date. Il ne remplace pas
l'administration : vérifiez auprès du service concerné avant une démarche importante.

## Contact

Questions et signalements : https://github.com/kdev1966/kifesh/issues

---

# كيفاش : سياسة الخصوصية

نسخة 3 ديسمبر 2026، لتطبيق كيفاش 0.1.0 (أندرويد)، الموزَّع عبر kdev Store.

**باختصار:** لا حساب، لا إشهار، لا قياس للجمهور، ولا خادم خاص بالتطبيق. أسئلتك تُعالَج على هاتفك.

**ما يبقى على الهاتف:** بطاقات الإجراءات المضمَّنة في التطبيق وتلك التي تفتحها من «دليل»، قائمة بطاقات «دليل» التي
فتحتها وتاريخ فتحها، الأسئلة المطروحة دون إنترنت إلى حين أول اتصال Wi-Fi، لغة التطبيق ولغة الإملاء والمكان المختار، والوثائق التي تؤشّر عليها في «ملفاتي». حذف بيانات التطبيق أو إزالته
يمحو كل ذلك.

**ما يخرج من الهاتف:**
- **دليل (dalil.gov.tn):** إذا لم يجد التطبيق جوابًا، يبحث في «دليل» تلقائيًا عبر Wi-Fi، أو بضغطة منك عبر بيانات
  الهاتف. تُرسَل الكلمات العربية المفيدة من السؤال فقط، دون اسمك أو رقمك أو معرّف للجهاز. مرة في اليوم، وعبر Wi-Fi فقط،
  يطلب التطبيق آخر نسخة من بطاقات «دليل» التي فتحتها منذ أكثر من 30 يومًا.
- **Hugging Face:** إذا وافقت، يُنزَّل نموذج البحث بالمعنى (حوالي 310 ميغابايت)، عبر Wi-Fi افتراضيًا.
- **خدمة الصوت في الهاتف (Google غالبًا):** عند الضغط على الميكروفون، قد تُرسَل الصوت إلى Google لتحويله إلى نص، وتنطبق
  حينها سياسة Google. لا يتلقى التطبيق إلا النص ولا يسجّل صوتك.

**الأذونات:** الإنترنت وحالة الشبكة، الميكروفون (يُطلب عند أول ضغطة)، الإشعارات وخدمة المقدّمة لتنزيل النموذج، وإبقاء
الجهاز يقظًا والتشغيل عند الإقلاع لمهام الخلفية عبر Wi-Fi.

**البطاقات:** يعرض التطبيق نص المصادر الرسمية دون إعادة صياغته، مع مصدره وتاريخه. تحقّق من الإدارة المعنية قبل أي إجراء مهم.

**التواصل:** https://github.com/kdev1966/kifesh/issues
