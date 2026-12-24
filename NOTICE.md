# Van anderen, en niet onder de MIT-licentie

De MIT-licentie in [LICENSE](LICENSE) geldt voor de code en teksten van Ergo-Buddy zelf. Niet voor:

| Wat | Waar | Licentie |
|---|---|---|
| Lettertype Ubuntu | `android/shared/src/commonMain/composeResources/font/` | Ubuntu Font Licence 1.0 ([tekst](docs/licenses/ubuntu-font-licence.txt)) |
| Bibliotheken van derden | niet in deze repository; de build haalt ze op | hun eigen licentie (onder meer Apache 2.0, MIT en BSD). Wat in de Android-app zit staat in `libraries.txt` en wat in de iPhone-app zit in `libraries-ios.txt`, met de licentieteksten ernaast in `android/shared/src/commonMain/composeResources/files/licences/`; de app toont ze onder Instellingen, Over |
| Gradle wrapper | `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/` | Apache 2.0 |
| Stemclips van de coach | niet in deze repository; ze worden bij het bouwen toegevoegd | gemaakt met Azure Speech, onder de voorwaarden van Microsoft |
| Naam **Ergo-Buddy** en het logo | onder meer de app-iconen in `android/app/src/*/res/` | niet vrijgegeven: gebruik ze niet voor je eigen versie |

Concept2, PM5, WaterRower en Strava zijn merken van hun eigenaars. Ergo-Buddy is niet aan hen verbonden; de namen zeggen alleen met welke apparaten en diensten de app werkt. De manier waarop de app de ergometers leest volgt de openbare Bluetooth-specificaties (Fitness Machine Service van de Bluetooth SIG; "Concept2 PM Bluetooth Smart Communication Interface Definition"). Die documenten zelf staan niet in deze repository.
