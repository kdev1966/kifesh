# Spike dalil.gov.tn — 27/11/2026

But : savoir comment récupérer les fiches de démarches de dalil.gov.tn pour le seeder et pour le cache de l'app.
Méthode : lecture du JavaScript public du site (Angular) puis appels réels à l'API, à raison d'environ un appel par seconde
(une quarantaine d'appels au total).

## 1. Ce qu'est le site

- `https://dalil.gov.tn/` redirige vers `/frontoffice/` (en **http** : la redirection perd le https ; l'API, elle, est
  en https avec un certificat valide). `www.dalil.gov.tn` répond 404.
- Application Angular rendue côté client : le HTML ne contient rien, tout passe par une **API JSON publique**.
- Version du site : `2026.1.0-12`. Authentification Keycloak (`auth.dalil.gov.tn`) seulement pour l'espace personnel
  (favoris, commentaires, notes). Le reCAPTCHA ne protège que le formulaire de contact.
- Pas de `robots.txt` ni de `sitemap.xml` (404). Conditions de réutilisation : pas trouvées, **à chercher** (pages
  « من نحن » / FAQ, ou demande au ministère).

## 2. L'API (sans compte, sans clé)

Base : `https://dalil.gov.tn/api-gateway/frontoffice-service`

| Usage | Appel | Réponse |
|---|---|---|
| Recherche plein texte | `GET /elastic-request/public/json-data/176?param1=pnpa_procedure&param2=<texte>` | `{data:[fiche complète…], total, hasNext, hasPrevious}` |
| Autocomplétion | `GET /elastic-request/public/json-data/671?param1=pnpa_procedure&param2=<texte>` | — (non essayé) |
| **Toutes les fiches d'un ministère** | `GET /elastic-request/public/json-data/206?param1=pnpa_procedure&param2=<nom arabe du ministère>` | fiches complètes, 553 pour la Finance en un appel |
| Filtres (texte, ministère, public…) | `GET /elastic-request/public/json-data/301?param1=pnpa_procedure&param2=&param3=&param4..8` | sans filtre : **plafonné à 1 000** sur 2 466 |
| Liste des ministères | `GET /request/public/json-data/99` | 25 ministères : `ministry_name_ar`, `ministry_name_fr`, `published_procedure_count`, logo |
| Détail d'une fiche | `GET /request/public/json-data/110?param1=<uuid>` | en-tête : frais, délai, validité, version, date de publication |
| Morceaux d'une fiche | `113` conditions · `114` documents (avec `link` vers le formulaire) · `115` étapes · `116` textes de loi · `117`–`120` structures | `?param1=<uuid>` |
| Bureaux qui reçoivent | `GET /elastic-request/public/json-data/460?param1=pnpa_procedure&param2=<uuid>` | lieux avec GPS, horaires (été, ramadan), téléphone |
| Arbre « événements de vie » | `281` racine · `284` détail · `286` enfants · `288` fil d'Ariane | `?param1=<uuid>` |

Lien public d'une fiche, à afficher comme source : `https://dalil.gov.tn/frontoffice/map/procedure/<uuid>`.

Réponses rapides (≈ 0,3 s), en-têtes `no-store`, aucune limite de débit rencontrée.

## 3. Une fiche

La recherche renvoie la fiche **entière et structurée** (≈ 23 Ko de JSON, surtout à cause des bureaux et de leurs
coordonnées). Champs utiles :

- `uuid`, `code` (ex. `07-01-0038`), `version_label`, `publication_date` (epoch ms)
- `legal_name_ar` — **titre en arabe seulement**
- `ministry[]`, `structure[]` (`label` arabe), `target_people[]`
- `required_document[]` (`procedure_required_document`, `attachment`, `type`)
- `necessary_condition[]`, `completion_stage[]` (avec `display_order`), `legal_reference[]`
- `procedure_fee`, `fee_amount`, `fee_type[]`, `payment_proof_method[]`, `tariff_table_link`
- `procedure_processing_deadline`, `procedure_validity_duration`, `follow_up_notification_method`
- `rel_structure_receiving[]`, `rel_structure_finalizing[]` (bureaux, GPS, horaires)
- `deactivated` : **vrai pour toutes** les fiches vues (2 466) ; sens inconnu, à ne pas utiliser comme filtre.

## 4. Constats qui changent le PRD

1. **Collecte complète facile.** 25 appels « par ministère » (≤ 553 fiches chacun) récupèrent les 2 466 fiches (le
   total annoncé par les ministères est 2 484). Pas besoin de récursion « profondeur 1–2 » : on prend **tout**.
   Taille estimée après tri des champs : quelques Mo de SQLite.
2. **Pas de parsing HTML.** Les champs officiels arrivent déjà séparés (documents, conditions, étapes, frais, délais) :
   le schéma `raw_text` seul du PRD est à remplacer par des champs structurés.
3. **Arabe seulement.** Aucun titre ni texte en français. « passeport » et « باسبور » renvoient 0 résultat :
   la couche alias darija / arabizi / français et la recherche par le sens sont indispensables.
4. **Trous de couverture majeurs.** Le ministère de l'Intérieur publie **0** fiche (Technologies de la communication
   aussi). Les démarches les plus demandées du quotidien — CIN, passeport, extrait de naissance, bulletin n° 3,
   certificat de résidence en Tunisie — n'existent sur Dalil **que dans leur version consulaire** (Affaires
   étrangères, pour les Tunisiens à l'étranger). L'état civil des municipalités n'y est pas non plus.
   Le permis de conduire est partiel (ATTT, Transport).
5. **La recherche du site est faible** (par mots, sans tolérance : « بطاقة رمادية » donne des fiches culturelles).
   Une bonne recherche locale est un vrai plus pour l'utilisateur.
6. **Bonus non prévu :** bureaux avec GPS et horaires, liens des formulaires, tableaux de tarifs. À garder pour plus tard
   (hors MVP).

## 5. Risques

- API non documentée : identifiants de requêtes (`176`, `206`…) et index `pnpa_procedure` peuvent changer à une mise à
  jour du site. Parade : le seeder échoue bruyamment ; l'app tolère l'échec (base locale d'abord) ; les identifiants
  viennent d'une petite config livrée avec la base, modifiable sans nouvelle logique.
- Droits de réutilisation non vérifiés (voir § 1).
- Charge : rester poli (1 appel/s, `User-Agent` honnête, cache), surtout depuis des milliers de téléphones : l'app ne
  doit appeler Dalil que pour une fiche précise ou une recherche manquée, jamais pour tout recharger.

## 6. Questions ouvertes

- Où trouver les démarches de l'Intérieur et des municipalités ? (sites officiels du ministère de l'Intérieur,
  `e-services` municipaux, portail des collectivités locales…) — nouveau spike, ou on les écrit à la main avec source.
- Conditions de réutilisation des données de Dalil.
