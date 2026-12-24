# Plan voor de apps

## Waar we staan
- **Android:** werkt en is bij testers. Workouts, trainingsschema's, FTP-test, conditie volgen, delen als afbeelding, groepsworkouts, optioneel account.
- **iPhone:** de gedeelde logica en schermen en de iPhone-specifieke delen zijn geschreven, maar nog nooit op een Mac of iPhone gebouwd ([docs/ios.md](docs/ios.md)).

## iPhone
Alleen iPhone, vanaf iOS 17, app-id `nl.ergobuddy`, naam Ergo-Buddy. Volgorde:

1. De gedeelde code bouwt voor iOS (in CI op een Mac-runner).
2. Een iOS-project (`iosApp/`) dat de gedeelde schermen toont, met de demo.
3. Bluetooth: ergometer en hartslagband.
4. Stem, scherm aan, training in de achtergrond.
5. Account: sleutelhanger, koppelen; delen, export en import; links.
6. TestFlight, testen op een echte iPhone, daarna de App Store.

## Winkels
Play Store en App Store: ontwikkelaarsgegevens, privacyformulieren, teksten en beelden, een testperiode.
