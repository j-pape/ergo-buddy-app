# The iPhone app

iPhone only, iOS 17.0, bundle id `nl.ergobuddy`. **Status (26 December 2026): in testing through TestFlight, not in the App Store yet.**

- Every change is built and tested in the iOS simulator by the `ios` workflow.
- Tried on a real iPhone: installing through TestFlight, turning the screen, the coach voice, finding a heart rate strap, and a group workout together with an Android phone.
- Not confirmed yet: a whole workout with the screen off, and join links that open the app (see below).

## Where things are
- `android/shared` holds screens and logic for both platforms; `src/iosMain/kotlin/nl/ergobuddy/ios/` is what iOS adds (host, Bluetooth, voice, Keychain, sharing, orientation).
- `iosApp/`: the XcodeGen project (`project.yml`), `Info.plist`, privacy manifest, entitlements and the Swift sources, which keep CoreBluetooth, the Keychain and the orientation behind small bridges.

## Building (needs a Mac, or the `ios` workflow)
```
cd iosApp && xcodegen generate
xcodebuild -project ErgoBuddy.xcodeproj -scheme ErgoBuddy -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```
The build phase runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`. On Linux the Kotlin code can be compiled, not linked: `./gradlew :shared:compileKotlinIosSimulatorArm64`.

## Voice clips
iOS reads Opus from CAF, not from Ogg. After adding the clips ([voice.md](voice.md)): `node iosApp/tools/voice-to-caf.mjs android/shared/src/commonMain/composeResources/files/voice/nl` (needs ffmpeg), and the same for `voice/en` when English is on. The packets are not re-encoded and every clip is checked. Without `.caf` files the app speaks with the voice of the phone.

## In the background
`bluetooth-central` keeps the data of the rowing machine and the strap coming while the screen is off; `audio` lets the coach speak then, with the audio session active only while a sentence sounds. No silent audio and no other trick. Whether iOS keeps the app running through a whole workout still has to be tried on a phone.

## Bluetooth logs
Unlike the Android app, the iPhone app writes no raw Bluetooth log.

## Join links
`https://ergo-buddy.nl/groep` opens the app through a universal link (`ErgoBuddy.entitlements`); that also needs the website's `apple-app-site-association` file with the Apple team id. Without it the link opens the website; typing the code always works.
