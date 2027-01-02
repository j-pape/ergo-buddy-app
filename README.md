# Ergo-Buddy

Een trainingsapp voor de roeiergometer: workouts met doelzones, een grote meter op het scherm en een coachstem. In het Nederlands en in het Engels (dan heet de app ErgMate). "Zwift zonder de 3D-wereld". Werkt met ergometers en hartslagbanden via Bluetooth, of eerst met de ingebouwde demo.

_A training app for indoor rowing, in Dutch and English. For Android and iPhone, both in testing._

De app kan gekoppeld worden aan een account op [ergo-buddy.nl](https://ergo-buddy.nl) (alleen op uitnodiging). Zonder account blijft alles op de telefoon. De website en de server staan niet in deze repository.

Het internet gebruikt de app voor drie dingen en niet voor meer: het account, groepsworkouts, en anonieme tellingen van hoeveel workouts en games worden gestart en afgemaakt. Die tellingen gaan alleen weg na een ja in de eerste start (of in Instellingen > Privacy & data), zonder naam, account, installatie-id of tijd; wat ze bevatten staat in `contracts/usage/`. Zonder dat ja verstuurt de app er niets van.

## Bouwen en testen

Zonder Android Studio, met Docker (vanuit `android/`):

```
docker compose --profile test run --rm core-test                                   # logica en opslag
docker compose --profile tools run --rm gradle :shared:jvmTest                     # schermen
docker compose --profile tools run --rm gradle :app:assembleDebug :app:testDebugUnitTest
```

Met een eigen JDK 21 en Android SDK werkt `./gradlew` met dezelfde taken. iPhone: zie [docs/ios.md](docs/ios.md); de iOS-build draait op een Mac of in GitHub Actions.

## De coachstem

De opgenomen stem staat niet in deze repository. Zonder clips bouwt en werkt de app gewoon, en spreekt hij met de stem van je toestel. Zelf clips maken of toevoegen: [docs/voice.md](docs/voice.md).

## Gedeeld met de website

`contracts/` beschrijft wat app en website uitwisselen, met voorbeelden waartegen beide getest worden. De workoutbibliotheek van de app staat in `contracts/library/`.

## Licentie

[MIT](LICENSE). Niet alles valt daaronder: het lettertype, de bibliotheken van derden, de stemclips en de naam en het logo "Ergo-Buddy". Zie [NOTICE.md](NOTICE.md).
