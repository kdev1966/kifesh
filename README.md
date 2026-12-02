# Kifesh (كيفاش)

Application Android qui aide à trouver **la bonne démarche administrative tunisienne** (pièces à fournir, conditions,
étapes, lieu de dépôt, délais, frais), en **darija**, **arabe**, **français** ou **arabizi**, au clavier ou à la voix.

- **Hors ligne et sans coût récurrent** : les fiches sont dans une base SQLite livrée avec l'app ; la recherche et l'IA
  (llama.cpp, EmbeddingGemma, Gemma 3 1B facultatif) tournent sur le téléphone.
- **Le texte officiel, jamais réécrit** : l'IA choisit la fiche, elle ne rédige rien. Chaque fiche affiche sa source,
  la date de son contenu et la date de collecte.
- Sources : [dalil.gov.tn](https://dalil.gov.tn) et le guide des services du ministère de l'Intérieur, plus quelques
  fiches rédigées à la main avec leurs sources officielles.

> Application **non gouvernementale**, en cours de développement (étape 1). Toujours vérifier une démarche sur la
> page officielle.

## Organisation

```
app/        application Android (Kotlin, Jetpack Compose, llama.cpp en JNI)
seeder/     construction de la base (Python 3.12, darija-core)
PRD.md      cahier des charges
claudedocs/ études préalables (API Dalil, guide de l'Intérieur)
```

## Construire

```sh
# Application (JDK 17, NDK 27 ; llama.cpp est téléchargé au premier build)
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Seeder
cd seeder
python3.12 -m venv .venv && .venv/bin/pip install -e '.[dev]'
.venv/bin/pytest
.venv/bin/kifesh-seeder          # → out/kifesh.db et rapports/collecte.md (réponses en cache dans out/cache)
.venv/bin/kifesh-seeder --rafraichir   # rappelle Dalil et le guide de l'Intérieur (1 requête/s)
```

Les fiches manuelles (`seeder/fiches/`) ne sont livrées qu'une fois relues : ajouter `relu_par` et `relu_le`.
