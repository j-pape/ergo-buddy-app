# Een release maken (APK en app bundle)

Een release wordt gebouwd op de eigen pc, vanuit een schone checkout van deze repository op `main`. De sleutel en de stemclips staan **buiten** de repository.

## Eenmalig
1. Een eigen sleutel: `tools/release/create-keystore.sh` (komt in `~/.ergo-buddy-signing/`; bewaar een kopie). Voor Google Play eventueel een aparte uploadsleutel in `~/.ergo-buddy-upload/`, in dezelfde opzet.
2. De stemclips (`*.ogg` en `manifest.json`) in `~/.ergo-buddy-voice/`, en voor een build met Engels ook in `~/.ergo-buddy-voice-en/`, zie [voice.md](voice.md).

## Per release
```
git switch main && git pull
tools/release/build-release.sh --version <versie>
```
Nodig: Docker (of `ERGO_BUILD_CMD`), node, ffprobe en python3. De eerste keer haalt de controle van de bundle `bundletool` op (vaste versie, gecontroleerd op SHA-256).

Het script:
- controleert dat de clips bij de zinnenlijst horen, zet ze alleen voor de bouw in de app en haalt ze daarna weg (Azure is niet nodig);
- bouwt de APK en de app bundle (AAB) met dezelfde versie;
- controleert van beide: pakketnaam, versie, certificaat, niet debugbaar, alleen de verwachte rechten, groepen, schema's en het aantal clips; van de bundle ook dat een telefoon alles krijgt en de 16 KB-uitlijning;
- zet beide in `release-out/` en toont het certificaat. Elke volgende versie moet hetzelfde certificaat hebben.

De games (Race, Slingshot, Bingo, Bergop, Schatduiken, Touwtrekken, Commando), de groepen en de schema's zitten er standaard in. `--no-games` en `--no-schedules` laten ze weg (`--race` mag nog, maar doet niets meer). Het script leest het resultaat uit de gebouwde APK en uit de bundle (`Games: ja`, `Groepen: ja`, `Schema's: ja` in de uitvoer) en stopt als APK en bundle het niet eens zijn of als het niet is wat de opties vroegen. Met `--public` stopt het ook als groepen, schema's of games ontbreken zonder dat je ze met een optie uitzette. Voor iOS staan dezelfde schakelaars als constanten in `MainViewController.kt`; `GamesEnabledInStoreBuildTest` laat de tests falen als ze uit staan.

**Engels** (de app in het Engels, de naam ErgMate en Instellingen > Taal) zit vanaf 0.8.0 in elke build, ook in een release-build. Bij de eerste start van zo'n versie blijft wie al een profiel heeft Nederlands; een nieuwe installatie volgt de taal van de telefoon. Het script meldt `Engels: ja/nee` in de uitvoer.

Met Engels hoort de **volledige** Engelse set erbij (`~/.ergo-buddy-voice-en/`): `build-release.sh` (en elke release-build van Gradle) stopt als er een clip ontbreekt of een tekst niet klopt. Met Engels uit gaat er geen Engelse clip mee en zoekt het script er niet naar; staan ze toch in de app-map, dan stopt de release-build.

Uitzetten (altijd Nederlands, geen regel Taal, overal de naam Ergo-Buddy, geen bewaarde taalkeuze):
- Android, voor één bouw: `tools/release/build-release.sh --no-english` (of `-PenglishEnabled=false`);
- Android, voortaan: in `android/app/build.gradle.kts` de standaard van `englishEnabledRelease`, en in `build-release.sh` `ENGLISH=false`;
- iPhone (ook TestFlight): in `iosApp/project.yml` bij `Release` `ERGO_ENGLISH_ENABLED: "NO"`;
- de test `EnglishSwitchTest` legt vast dat het aan staat: pas hem in dezelfde pull request aan.

Wie Engels in een uitgegeven versie had en een build zonder krijgt, ziet de app weer in het Nederlands; de gegevens blijven.

Schrijf bij elke nieuwe versie het stuk in `CHANGELOG.md` en in `CHANGELOG.en.md`; een test houdt de versies gelijk.

R8 (krimpen en versluieren) staat standaard uit. `--minify` zet het aan, maar het is nog niet bewezen dat de app dat overleeft.

Zijn de zinnen veranderd, dan moeten eerst de nieuwe clips gemaakt worden ([voice.md](voice.md)).

## Goed om te weten
Een debug-build heeft een eigen app-id (`nl.ergobuddy.debug`) en staat naast de echte app. Vanaf database-schema 4 kan een oudere APK niet over een nieuwere installatie heen.
