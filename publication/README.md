# Publication sur le kdev Store (PRD § 12, étape 8)

- `fiche.json` : nom, résumé, description, icône et captures de la fiche du catalogue public (format de
  `kstore modifier`, chemins relatifs à ce dossier).
- `kifesh.png` : icône du catalogue (512 px), dessinée par `icone.py` d'après l'icône vectorielle de l'app.
- `captures/` : captures du Redmi Note 8, sans barre d'état ni données personnelles (accueil en arabe ; réponse en bref, fiche et pièces à cocher en français).
- `confidentialite.md` : politique de confidentialité (français, arabe), liée depuis la description.

## Clé de signature

`~/.kdev-cles/kifesh-release.p12` (alias `kifesh`, RSA 4096), mot de passe dans le trousseau macOS, service
`kdev-cle-kifesh`. Hors du dépôt. Toutes les mises à jour doivent être signées par elle : la sauvegarder avec les autres
clés (`kdev-store/kstore/sauvegarder-cles.sh`). Empreinte SHA-256 du certificat :
`481c7e2077ae13f97325c225cb39e5a0b4dcafc1c13d70cb8ffc603d102e0efc`.

## Publier une version

    ./gradlew :app:assembleRelease          # APK signé : app/build/outputs/apk/release/app-release.apk
    cd ~/Desktop/XIAO/kdev-store/kstore
    .venv/bin/kstore publier ~/Desktop/MobileProjects/kifesh/app/build/outputs/apk/release/app-release.apk \
        --catalogue public --categorie Outils --nouveautes "…"
    .venv/bin/kstore modifier ~/Desktop/MobileProjects/kifesh/publication/fiche.json --catalogue public
    .venv/bin/kstore verifier --en-ligne

La version de mise au point s'installe sous le paquet `com.kdev66.kifesh.debug` et cohabite avec celle du store.
