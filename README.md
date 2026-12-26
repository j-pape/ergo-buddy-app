# Ergo-Buddy

Een trainingsapp voor de roeiergometer: workouts met doelzones, een grote meter op het scherm en een Nederlandse coachstem. "Zwift zonder de 3D-wereld". Werkt met ergometers en hartslagbanden via Bluetooth, of eerst met de ingebouwde demo.

_A training app for indoor rowing, in Dutch. For Android and iPhone, both in testing._

De app kan gekoppeld worden aan een account op [ergo-buddy.nl](https://ergo-buddy.nl) (alleen op uitnodiging). Zonder account blijft alles op de telefoon. De website en de server staan niet in deze repository.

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
