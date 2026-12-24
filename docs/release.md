# Een release-APK maken

1. Eenmalig een eigen sleutel maken: `tools/release/create-keystore.sh` (hij komt buiten de repository, in `~/.ergo-buddy-signing/`; bewaar een kopie).
2. Stemclips toevoegen als je ze hebt ([voice.md](voice.md)).
3. `tools/release/build-release.sh --version <versie>` vanuit een schone stand. Het script controleert de APK en zet hem in `release-out/`.

Een debug-build heeft een eigen app-id (`nl.ergobuddy.debug`) en staat naast de echte app.

Vanaf database-schema 4 kan een oudere APK niet over een nieuwere installatie heen.
