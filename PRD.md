# PRD — Kifesh (كيفاش, nom de travail) : assistant des démarches administratives tunisiennes, hors ligne

**Version :** 2.1 — 02/12/2026

**Exécution :** Claude Code

**Plateforme :** Android natif (Kotlin + Jetpack Compose), minSdk 26, arm64-v8a

**Distribution :** kdev Store (`https://store.kdevserver.ovh`, catalogue public), pas Google Play

**Études préalables :** [`claudedocs/spike-dalil.md`](claudedocs/spike-dalil.md), [`claudedocs/spike-interieur.md`](claudedocs/spike-interieur.md)

> **Nom de travail : « Kifesh » (كيفاش, « comment ? » en darija)**, paquet `com.kdev66.kifesh`. Le nom définitif sera
> fixé avant la publication de l'app (§ 11).

---

## 1. Vision

Une application Android qui aide les citoyens à trouver **la bonne démarche administrative tunisienne** : les pièces
à fournir, les conditions, les étapes, le lieu de dépôt, les délais et les frais officiels. On l'interroge en
**darija**, en **arabe**, en **français** ou en **arabizi**, au clavier ou à la voix.

Elle répond à un problème de coût : un assistant qui interroge un LLM dans le cloud paie chaque question, et son coût
grandit avec son succès. Ici, tout le travail d'IA se fait **sur le téléphone**, et les fiches sont **dans une base
livrée avec l'app**.

### Principes

1. **Zéro coût récurrent.** Pas de serveur à nous, pas d'API payante. Recherche et IA tournent sur le téléphone ;
   les modèles se téléchargent depuis Hugging Face ; l'app est distribuée par le kdev Store.
2. **Le texte officiel, jamais réécrit.** L'IA ne fait que **choisir** la fiche ; elle ne rédige ni règle, ni liste de
   pièces. L'app affiche le texte de la source, sa source, la date du contenu et la date de collecte.
3. **Les règles d'abord, le modèle ensuite** (comme AuraNote). L'app est complète **sans** modèle de langue : la
   recherche par mots et par alias suffit pour répondre. EmbeddingGemma améliore la recherche ; Gemma 3 1B n'arbitre
   que les cas ambigus, en sortie fermée.
4. **Sobre en données mobiles.** Téléchargements lourds en Wi-Fi par défaut ; aucun appel réseau en arrière-plan sur
   données mobiles.

---

## 2. Sources de données

| Source | Contenu | Langues | Mode | Fiches |
|---|---|---|---|---|
| **Dalil** (`dalil.gov.tn`) | Démarches de 23 ministères (Intérieur absent) | arabe | API JSON publique, au build **et** à la demande dans l'app | ≈ 2 466 |
| **Intérieur** (`services.interieur.gov.tn/wap/`) | CIN, passeport, B3, résidence, perte/vol, légalisation, copie conforme, gouvernorat | arabe + français | HTML statique, **au build seulement** (certificat TLS incomplet) | ≈ 33 |
| **Manuelle** | État civil (naissance, mariage, décès), et notes de mise à jour des fiches datées | arabe + français | Fichiers YAML dans le dépôt, relus à la main, chacun avec ses sources officielles | ≈ 10–20 |

Exclue : **idaraty.tn** (site privé, « tous droits réservés », `robots.txt` interdit les robots d'IA).

### 2.1 API Dalil (détail dans le spike)

Base `https://dalil.gov.tn/api-gateway/frontoffice-service`, sans compte ni clé.

- Liste des ministères : `GET /request/public/json-data/99`
- Toutes les fiches d'un ministère : `GET /elastic-request/public/json-data/206?param1=pnpa_procedure&param2=<nom arabe>`
- Recherche : `GET /elastic-request/public/json-data/176?param1=pnpa_procedure&param2=<texte arabe>`
- En-tête d'une fiche : `GET /request/public/json-data/110?param1=<uuid>` ; morceaux `113`–`116` (conditions,
  documents, étapes, textes de loi)
- Lien public : `https://dalil.gov.tn/frontoffice/map/procedure/<uuid>`

Ces identifiants (`99`, `176`, `206`…) ne sont pas documentés : ils vivent dans la table `meta` de la base livrée,
pas dans le code, pour être corrigés par une simple nouvelle base.

### 2.2 Guide de l'Intérieur

Pages `wap/{ar,fr}/docs/demarches/{01,02,03,05,07,08}.html`, structure `h3` (cas) / `h4` (intitulé) / listes
(Conditions, Pièces, Lieu de dépôt, Délais). Contenu de **2013** : chaque fiche porte `content_date = 2013`, et les
fiches CIN, passeport et B3 reçoivent une note de mise à jour manuelle sourcée (ex. CIN obligatoire dès 15 ans,
loi n° 22 de 2024).

---

## 3. Architecture

```
Téléphone
  ├─ UI Compose (recherche texte/voix, choix, fiche)
  ├─ Recherche : normalisation → FTS + alias → vecteurs (EmbeddingGemma) → fusion → [Gemma 3 1B]
  ├─ SQLite livrée (assets) : fiches, alias, FTS, vecteurs, meta
  ├─ Cache Dalil : recherche et rafraîchissement d'une fiche à la demande (Wi-Fi par défaut)
  └─ Modèles GGUF (téléchargés au premier lancement, vérifiés par SHA-256)

Mac (build)
  └─ Seeder Python : Dalil + Intérieur + YAML manuels → normalisation → alias → vecteurs → kifesh.db
```

### 3.1 Pile technique

| | |
|---|---|
| Langage, UI | Kotlin, Jetpack Compose, Material 3 ; interface arabe (RTL) et française |
| IA sur l'appareil | **llama.cpp en JNI**, repris d'AuraNote / RokyNote (pas MediaPipe) |
| Modèle de sens | **EmbeddingGemma 2, Q8_0 GGUF** (≈ 310 Mo) |
| Modèle d'arbitrage | **Gemma 3 1B it QAT Q4_0 GGUF** (≈ 720 Mo), **facultatif** |
| Base | SQLite livrée dans les assets, copiée au premier lancement ; plein texte **FTS4**, lu avec `SQLiteDatabase` d'Android (pas Room, dont la validation de schéma gère mal une base FTS livrée toute faite), sur un texte déjà normalisé par l'app |
| Réseau | OkHttp ; WorkManager pour les tâches de fond (contrainte `UNMETERED`) |
| Voix | `SpeechRecognizer` Android (`ar-TN`, `ar`, `fr-FR`) ; la recherche part dès la fin de la dictée (décision du 03/12/2026), la question reste modifiable |
| Seeder | Python 3.12 ; `llama-cpp-python` avec **le même fichier GGUF** que le téléphone, pour des vecteurs identiques ; **darija-core** ([darija-lab](https://github.com/kdev1966/darija-lab), Apache-2.0) pour la normalisation et l'arabizi |
| Construction | AGP 8.13, JDK 17, NDK 27 (pages de 16 Ko) — mêmes réglages qu'AuraNote |

### 3.2 Code repris

Décision du 02/12/2026 : **copie** (pas de module partagé entre projets), adaptée au paquet `com.kdev66.kifesh`.

- `llm/` d'AuraNote : `LlamaBridge`, `LlamaEngine`, `LlmService`, `EmbeddingService`, `SamplingParams` (grammaires
  GBNF), et le pont JNI `cpp/` (llama.cpp tiré par CMake, version figée). — étape 0
- Téléchargement des modèles : `TelechargementModeles` de RokyNote (reprise, contrôle de taille et SHA-256, service
  de premier plan), avec Hugging Face pour source au lieu du serveur à jeton. — étape 4
- Normalisation : **darija-core** fait référence (Python, dans le seeder) ; l'app en reçoit un **portage Kotlin**
  limité à `normalize` et `arabizi.to_arabic`, vérifié sur les mêmes cas de test (§ 5.1). — étape 1

---

## 4. Seeder (build)

Script Python dans `seeder/`, lancé avant chaque version.

1. **Dalil** : lire la liste des ministères (`99`), puis les fiches de chacun (`206`), **une requête par seconde**,
   `User-Agent` explicite. Garder les champs utiles (§ 7), écarter les bureaux et coordonnées (hors MVP).
2. **Intérieur** : lire les 12 pages du guide, avec la chaîne de certificats complétée (intermédiaire Sectigo) ;
   extraire les sections ; apparier les fiches arabes et françaises.
3. **Manuelles** : lire `seeder/fiches/*.yaml` (format en § 7.3), refuser toute fiche sans source https. Une fiche
   ou une note sans `relu_par` et `relu_le` n'est pas livrée ; `seeder/fiches/brouillons/` n'est pas lu.
4. **Normaliser** chaque texte (§ 5.1) et calculer `content_hash` (SHA-256 du contenu normalisé).
5. **Alias** : lire `seeder/alias.yaml` (darija, arabizi, français → fiches), écrit et relu à la main.
6. **Vecteurs** (`kifesh-vecteurs`, lancé à la fin de `kifesh-seeder`) : EmbeddingGemma sur « titre arabe | titre
   français, ministère, 5 premières pièces » (moins de pièces si le texte dépasse 512 tokens), avec la consigne de
   document d'EmbeddingGemma ; la question utilise la consigne de requête. Vecteurs de 768 valeurs lus par l'API bas
   niveau de llama-cpp-python (`Llama.embed` n'en lit que 512), livrés en **256 dimensions** : même score que 768
   sur le jeu d'évaluation (03/12/2026), base de 14,9 Mo au lieu de ≈ 22.
7. **Écrire** `kifesh.db` + un rapport : nombre de fiches par source, fiches sans titre, doublons, écarts avec la
   collecte précédente.
8. **Échouer bruyamment** si une source répond mal (format changé, moins de 90 % des fiches de la fois précédente).

---

## 5. Recherche

### 5.1 Normalisation (même code au build et sur le téléphone)

Référence : `darija.normalize(texte, Level.STANDARD)` de darija-core. Elle retire tatwil et diacritiques, unifie
أ إ آ ٱ → ا, ى → ي, ة → ه, chiffres arabes → latins, **sans toucher au lexique** : `برشا`, `علاش` et les lettres
maghrébines `ڨ ڥ پ چ` sont conservés. L'arabizi passe d'abord par `darija.to_arabic`. Français : minuscules, sans
accents.

Index plein texte : `texte_fts` (seeder) normalise chaque mot selon son écriture et retire toute ponctuation, car
FTS4 utilise le tokenizer `simple`, identique sur toutes les versions d'Android.

Le portage Kotlin est testé sur un fichier de cas `entrée → sortie` **généré par darija-core** et versionné dans le
dépôt : la moindre différence entre seeder et app fait échouer les tests.

### 5.2 Étapes

1. **Entrée** : texte, ou voix transcrite (recherche lancée dès la fin de la dictée, question modifiable ensuite).
2. **Candidats par les mots** : FTS4 sur titres, alias et pièces + correspondance exacte d'alias.
3. **Candidats par le sens** (si EmbeddingGemma est là) : vecteur de la question, cosinus contre toutes les fiches
   (≈ 2 500 vecteurs, calcul direct sans index).
4. **Fusion** : rang réciproque (RRF, k = 60, même poids pour les deux listes ; une fiche n'entre par le sens que si
   son cosinus atteint 0,7) → 5 meilleures fiches. La décision d'ouvrir reste celle des mots, et la fiche ouverte doit
   rester en tête après la fusion. Score du 03/12/2026 (jeu non relu) : 1re place 55 → 62 %, 3 premières
   66 → 73 %, ouverture fausse 1 % inchangée.
5. **Décision** :
   - Une fiche nettement en tête → l'afficher.
   - Plusieurs proches → si Gemma est disponible, lui demander de **choisir parmi les identifiants proposés**, avec une
     **grammaire** qui n'autorise que ces identifiants, `AUCUNE`, ou une question de clarification choisie dans une
     liste fermée (Tunisie / étranger ; première fois / renouvellement / perte). Sans Gemma, montrer les candidates
     et ces mêmes boutons de clarification.
   - Rien de satisfaisant → proposer la recherche sur Dalil (§ 6).

Gemma n'est jamais obligatoire : il n'est chargé que si le téléphone a au moins 4 Go de RAM et que le modèle est
présent. Il ne reste dans l'app que s'il améliore les résultats de l'évaluation (§ 8).

**Mesure du 03/12/2026 (étape 7) : Gemma 3 1B n'est pas gardé.** `kifesh-arbitrage` (seeder) rejoue l'arbitrage sur
les 90 questions ambiguës du jeu, avec le fichier de l'app (`ggml-org/gemma-3-1b-it-qat-GGUF`, Q4_0, sans compte
Hugging Face), une consigne qui numérote les candidates et une grammaire fermée (numéro, `NONE`, `CASE`). Résultat
(`seeder/rapports/evaluation-gemma.md`, jeu non relu) :
- 1re place 62 → 62 % : 3 bonnes fiches remontées, 2 bonnes fiches déplacées ;
- Gemma répond toujours un numéro, jamais `NONE` ni `CASE`, même pour une question hors sujet ;
- s'il **ouvre** son choix comme prévu ci-dessus, l'ouverture fausse passe de 1 à 37 % ;
- 2,2 s par question sur l'ordinateur, pour 720 Mo à télécharger.

L'app garde donc la liste des candidates et les boutons de clarification. Le gain possible est borné : la bonne fiche
n'est dans les 5 candidates sans être 1re que pour 20 des 90 questions ambiguës. À remesurer avec le même outil sur un
modèle plus grand ou un jeu relu.

---

## 6. Réseau et cache

- **Fiche locale** : affichage immédiat, sans réseau.
- **Recherche manquée** :
  - en **Wi-Fi** : interroger la recherche Dalil (`176`) avec la question normalisée (et ses alias arabes) ; montrer
    les résultats ; enregistrer les fiches ouvertes (`is_preseeded = 0`), calculer leur vecteur si le modèle est là ;
  - sur **données mobiles** : rien d'automatique ; bouton « Chercher sur Dalil (données mobiles) » ;
  - **hors ligne** : résultats locaux et message clair ; la question est gardée dans `pending_queries` et relancée
    par WorkManager au prochain Wi-Fi.
- **Rafraîchissement** : WorkManager (`UNMETERED`) met à jour les fiches Dalil **consultées** plus vieilles que
  30 jours (`110` + `113`–`116` par uuid), sans jamais tout recharger.
- Les fiches **Intérieur** et **manuelles** ne sont jamais téléchargées par l'app : elles changent avec une nouvelle
  base, publiée par le kdev Store.

---

## 7. Modèle de données

### 7.1 Tables

- **`procedures`**
  - `id` TEXT PK — `dalil:<uuid>`, `interieur:<page>-<n>`, `manuel:<slug>`
  - `source` TEXT NOT NULL — `dalil` | `interieur` | `manuel`
  - `source_url` TEXT NOT NULL — page officielle à ouvrir
  - `sources` TEXT NOT NULL — JSON, toutes les URL officielles citées (plusieurs pour une fiche manuelle)
  - `online_service_url` TEXT — démarche en ligne, s'il y en a une (b3.interieur.gov.tn, e-bawaba.tn…)
  - `title_ar` TEXT NOT NULL, `title_fr` TEXT
  - `ministry_ar`, `ministry_fr`, `structure_ar` TEXT
  - `audience` TEXT — `tunisie` | `etranger` | `tous`
  - `sections_ar` TEXT NOT NULL — JSON `{conditions[], documents[], etapes[], lieu, delai, frais, textes_de_loi[]}`
  - `sections_fr` TEXT — même forme, si la source a du français
  - `fee_amount` REAL — montant en dinars quand la source le donne
  - `update_note_ar`, `update_note_fr` TEXT — note manuelle de mise à jour, avec ses sources
  - `content_date` INTEGER — date du contenu si connue (publication Dalil, 2013 pour l'Intérieur)
  - `fetched_at` INTEGER NOT NULL, `content_hash` TEXT NOT NULL, `is_preseeded` INTEGER NOT NULL
- **`procedure_aliases`** : `id`, `procedure_id` → `procedures(id)` ON DELETE CASCADE, `alias_text`, `alias_norm`,
  `lang` (`darija` | `ar` | `fr` | `arabizi`)
- **`procedures_fts`** (FTS4) : `procedure_id`, `text_norm` (titres + alias + pièces, normalisés)
- **`embeddings`** : `procedure_id` PK → `procedures(id)` ON DELETE CASCADE, `model` (nom + SHA-256 du GGUF),
  `dim`, `vector` BLOB (float32 normalisé)
- **`pending_queries`** : `id`, `query_text`, `query_norm`, `created_at`, `status`
- **`meta`** : `db_version`, `seed_date`, identifiants de l'API Dalil, version de la table de normalisation

### 7.2 Mise à jour de la base livrée

À chaque nouvelle version de l'app : les fiches livrées remplacent les fiches livrées précédentes ; les fiches mises en
cache (`is_preseeded = 0`) sont gardées si leur `fetched_at` est plus récent, sinon remplacées. Les vecteurs dont le
`model` ne correspond plus sont recalculés.

### 7.3 Fiche manuelle (YAML)

```yaml
id: extrait-de-naissance
titre: { ar: "مضمون ولادة", fr: "Extrait de naissance" }
audience: tunisie
sections:
  ar: { documents: [...], lieu: "...", delai: "...", frais: "..." }
  fr: { documents: [...], lieu: "...", delai: "...", frais: "..." }
service_en_ligne: https://e-bawaba.tn
sources:
  - { url: "https://...", titre: "...", consulte_le: 2026-11-27 }
relu_par: <nom>
relu_le: 2026-11-27
```

---

## 8. Évaluation

Un jeu de **≥ 100 questions** (darija, arabe, français, arabizi, voix transcrite), chacune avec la ou les fiches
attendues, dans `seeder/evaluation.yaml`. Les questions sont rédigées par Claude, passées aux marqueurs de dialecte
de darija-core (son classifieur contrastif exige 25 mots et un modèle entraîné : inutilisable sur une question), puis
**corrigées par un locuteur tunisien**. Les corpus de darija-lab ne sont pas copiés (sujets sans
rapport, licences parfois absentes). Le seeder et l'app jouent ce jeu :

- mesures : bonne fiche en 1re place, dans les 3 premières, taux de « aucune réponse » ;
- comparaisons : mots seuls / mots + sens / mots + sens + Gemma ;
- latence et mémoire mesurées sur le Redmi Note 8 (4 Go) et un téléphone récent.

Les seuils d'acceptation sont fixés après la première mesure, pas avant.

---

## 9. Affichage d'une fiche

- Titre ; ministère et administration ; public visé (en Tunisie / à l'étranger).
- Sections dans l'ordre : conditions, pièces à fournir, étapes, lieu de dépôt, délai, frais, textes de loi — **texte
  de la source tel quel**.
- Note de mise à jour (fiches datées), clairement séparée du texte de la source.
- Bouton « Faire en ligne » si `online_service_url`.
- Pied de fiche toujours visible : **source** (lien ouvrable), **date du contenu**, **date de collecte**, et
  l'avertissement : application non gouvernementale, l'orientation automatique peut se tromper, toujours vérifier
  sur la page officielle.

---

## 10. Exigences non fonctionnelles

- **Mémoire** : modèles chargés à la demande et libérés après inactivité ; jamais les deux gros modèles en même
  temps sur un téléphone de moins de 6 Go.
- **Fils** : inférence et SQLite hors du fil principal.
- **Sans modèle** : l'app reste utilisable dès l'installation (FTS + alias).
- **Téléchargement des modèles** : EmbeddingGemma proposé au premier lancement, Wi-Fi par défaut, taille affichée,
  bouton explicite pour les données mobiles ; Gemma proposé ensuite, seulement si RAM ≥ 4 Go.
- **Permissions** : `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO` (demandée au premier appui sur le micro),
  `POST_NOTIFICATIONS` et service de premier plan pour le téléchargement des modèles. Rien d'autre.
- **Vie privée** : aucune donnée personnelle collectée ; les questions restent sur le téléphone, sauf la recherche
  Dalil (texte de la question seulement) et la voix si le téléphone utilise la reconnaissance en ligne de Google —
  à dire dans la politique de confidentialité.
- **Politesse envers Dalil** : une requête à la fois, au plus une par seconde, `User-Agent` qui nomme l'app,
  jamais de rechargement complet depuis l'app.
- **Journal de mise au point** (versions debug) : étapes de la recherche, scores, temps de chaque étape.

---

## 11. Points ouverts

1. **Nom définitif** de l'app, avant publication.
2. **Conditions de réutilisation** des contenus de Dalil et du guide de l'Intérieur (rien trouvé ; demander si besoin).
3. **Certificat de `*.interieur.gov.tn`** : expire le 18/12/2026 → faire la collecte de l'Intérieur (étape 1) avant.

Décidé le 02/12/2026 : copie du code d'AuraNote (§ 3.2) ; darija-core pour la normalisation (§ 5.1) ; questions
d'évaluation rédigées puis corrigées (§ 8) ; fiches manuelles :

| Fiche | Type |
|---|---|
| Extrait de naissance (مضمون ولادة), en Tunisie, avec la demande en ligne e-bawaba.tn | nouvelle |
| Acte de mariage | nouvelle |
| Extrait de décès | nouvelle |
| CIN : âge (15 ans, loi n° 22 de 2024), CIN biométrique, tarifs, demande en ligne | note de mise à jour |
| Passeport : passeport biométrique, tarifs, rendez-vous | note de mise à jour |
| Bulletin n° 3 : demande en ligne (b3.interieur.gov.tn), livraison par la poste | note de mise à jour |
| Permis de conduire : vérifier d'abord la couverture de Dalil (ATTT) | à vérifier |

---

## 12. Plan d'exécution

| Étape | Contenu | Fini quand |
|---|---|---|
| 0 | Dépôt git, projet Android vide qui compile (Compose, llama.cpp JNI repris), seeder Python vide avec tests | `assembleDebug` et `pytest` passent |
| 1 | Seeder : Dalil + Intérieur + YAML manuels → `kifesh.db` (sans vecteurs) ; normalisation partagée et testée | base produite, rapport de collecte relu |
| 2 | App : base livrée, recherche FTS + alias, écran de fiche complet (§ 9) | une question en arabe ou en darija ouvre la bonne fiche, hors ligne |
| 3 | Jeu d'évaluation + premier score « mots seuls » | score enregistré |
| 4 | Téléchargement des modèles + EmbeddingGemma (seeder et app) + fusion | score « mots + sens » mesuré |
| 5 | Cache Dalil, Wi-Fi / données mobiles / hors ligne, WorkManager | les trois cas essayés sur téléphone |
| 6 | Voix | dictée en `ar-TN` et `fr-FR` essayée |
| 7 | Gemma 3 1B avec grammaire fermée | gardé seulement si le score progresse — mesuré le 03/12/2026 : pas gardé (§ 5.2) |
| 8 | Publication kdev Store : clé de signature, fiche du catalogue, politique de confidentialité | `kstore verifier` passe, app installée depuis le store |

Tests unitaires dès l'étape 0 : normalisation, extraction de chaque source, fusion RRF, lecture de la sortie de
Gemma, logique réseau (Wi-Fi / données / hors ligne), mise à jour de la base livrée.
