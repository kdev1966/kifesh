# Spike ministère de l'Intérieur — 27/11/2026

But : combler le trou de Dalil (0 fiche de l'Intérieur) avec une source **officielle** : CIN, passeport, bulletin n° 3,
attestation de résidence, etc. Suite de [spike-dalil.md](spike-dalil.md), option C (sources officielles d'abord,
fiches écrites à la main pour le reste).

## 1. Sources examinées

| Source | Statut | Verdict |
|---|---|---|
| `services.interieur.gov.tn/wap/` — « الإرشاد الإداري » / « Vos Démarches » | **Officielle** (ministère de l'Intérieur) | ✅ **Retenue** |
| `www.interieur.gov.tn` | Officielle, portail d'actualités | Liens seulement (vers `services.` et `b3.`) |
| `b3.interieur.gov.tn` | Officielle, demande du B3 en ligne | Service, pas un guide ; à citer comme « faire en ligne » |
| `e-bawaba.tn` | Officielle, services en ligne (extrait de naissance…) | Derrière une connexion ; à citer comme lien seulement |
| `idaraty.tn` | **Privée** (« © Idaraty, tous droits réservés ») ; `robots.txt` **interdit les robots d'IA** (GPTBot, ClaudeBot, anthropic-ai…) | ❌ **Exclue** ; on n'y fait aucune requête de collecte |

## 2. Le guide de l'Intérieur

- Pages HTML statiques, `https://services.interieur.gov.tn/wap/{ar,fr}/docs/demarches/{01,02,03,05,07,08}.html`.
- **Arabe et français**, mêmes fiches dans les deux langues. `robots.txt` autorise `/wap/` (il ne ferme que les dossiers
  techniques de SPIP).
- Structure régulière : `h3` = cas (« Première fois », « Renouvellement »…), `h4` = intitulé, puis des listes `ul`
  pour **Conditions**, **Pièces à fournir**, **Lieu de dépôt**, **Délais**. Facile à extraire sans ambiguïté.
- **29 cas** (≈ 33 fiches en comptant les variantes « résidents à l'étranger » du passeport) :

| Page | Démarches |
|---|---|
| 01 CIN | première fois · renouvellement · modification · vol, perte, détérioration |
| 02 Passeport | première fois ou renouvellement (Tunisie / étranger) · modification · duplicata · pèlerinage |
| 03 Bulletin n° 3 | résidents en Tunisie · ayant résidé en Tunisie · Tunisiens de l'étranger de passage |
| 05 Sécuritaire | **attestation de résidence** · déclaration de perte · déclaration de vol · inscription et recensement militaires · carte de séjour (étrangers) |
| 07 Administratif | **légalisation de signature** · **copie conforme** · autorisation de cérémonie familiale |
| 08 Régional (gouvernorat) | nature d'un immeuble · cas social · indigence · activité agricole · possession · rédacteur public · débit de tabac · taxi · carte professionnelle transport |

Même collecte pour tout le guide : 12 pages, une requête par seconde.

## 3. Limites

1. **Contenu daté.** Les pages portent « © 2013 ». Exemple : la CIN y exige 18 ans, alors que la loi n° 22 de 2024
   l'a rendue obligatoire dès 15 ans ; rien sur la CIN et le passeport biométriques, ni sur les rendez-vous en ligne
   annoncés pour 2027. Les montants sont souvent absents (« timbre fiscal dû »).
   → Chaque fiche affiche « source : ministère de l'Intérieur, guide en ligne (contenu de 2013) » et l'avertissement
   habituel. Les fiches les plus demandées (CIN, passeport, B3) reçoivent une **note de mise à jour relue à la main**,
   avec la source officielle de chaque changement.
2. **Certificat TLS incomplet** sur `*.interieur.gov.tn` : le serveur n'envoie pas l'intermédiaire Sectigo
   « Public Server Authentication CA DV R36 ». Android ne le va pas chercher seul.
   → Le seeder s'en sert (fichier `bundle.pem` : racines + intermédiaire) ; l'app ne télécharge **pas** ce site
   en direct : ces fiches viennent uniquement de la base livrée, mise à jour avec l'app.
   Le certificat expire le **18/12/2026** : à revérifier au moment de la collecte.
3. **État civil absent** : extrait de naissance, acte de mariage, décès relèvent des municipalités ; ils ne sont ni
   dans Dalil (hors version consulaire) ni dans ce guide. → À écrire à la main (partie « B » de l'option C), en citant
   e-bawaba.tn pour la demande en ligne.

## 4. Conséquences pour le seeder et le schéma

- Deux sources automatiques : `dalil` (2 466 fiches, arabe) et `interieur` (≈ 33 fiches, arabe + français), plus une
  source `manuelle` (fiches rédigées, avec la liste de leurs sources).
- Champs communs : titre, conditions, pièces, étapes, lieu de dépôt, délais, frais (quand connus), ministère,
  `source`, `source_url`, `source_date` (date du contenu quand elle est connue, 2013 ici) et `fetched_at`.
- Les fiches consulaires de Dalil (CIN, passeport, B3 pour l'étranger) et celles de l'Intérieur coexistent :
  la clarification « vous êtes en Tunisie ou à l'étranger ? » devient une vraie question de l'app.
