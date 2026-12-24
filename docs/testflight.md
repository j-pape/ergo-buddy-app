# iOS-build naar TestFlight

De workflow `ios-testflight` bouwt, ondertekent en uploadt zonder eigen Mac. Hij start alleen met de hand, vanaf `main`, en wacht op goedkeuring.

## Eenmalig instellen
1. GitHub, Settings, Environments: maak `release`, met jezelf als verplichte goedkeurder en alleen de tak `main`.
2. Zet in die environment de secrets: `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8` (App Store Connect API-sleutel), `AZURE_SPEECH_KEY`, `AZURE_SPEECH_REGION` (voor de stem).
3. Apple Developer, Certificates, Identifiers & Profiles, Identifiers: registreer de App ID `nl.ergobuddy` (explicit) en zet de capability **Associated Domains** aan. Zonder die capability mislukt het ondertekenen.
4. App Store Connect: maak de app aan met bundle-id `nl.ergobuddy`.

## Uploaden
Actions, `ios-testflight`, Run workflow, goedkeuren. Daarna verwerkt Apple de build; testers beheer je in App Store Connect onder TestFlight.

Er worden geen bouwbestanden als artifact bewaard: in een openbare repository kan iedereen die downloaden.
