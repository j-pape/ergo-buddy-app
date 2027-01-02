# De stem van de coach

De coach spreekt met vooraf opgenomen clips (`nl-NL-FennaNeural`, Azure Speech). Die staan **niet** in deze repository. Zonder clips bouwt de app gewoon en spreekt hij met de stem van het toestel.

- De zinnen staan in `android/core/src/commonMain/kotlin/nl/ergobuddy/core/voice/` (`DutchVoicePack`, `EnglishVoicePack`; `VoiceTemplates` kiest welke zin wanneer); de lijst met clips in `tools/voice/phrases.nl.json` en `phrases.en.json`.
- Engels (`voice.config.en.json`, Hollie) is nog niet opgenomen: de Engelse coach spreekt met de Engelse stem van de telefoon. Het genereren, het release-script en de workflows kunnen nog maar één taal.
- **Voor een release:** zet de clips in `~/.ergo-buddy-voice/`; `tools/release/build-release.sh` gebruikt ze daar vandaan ([release.md](release.md)).
- **Bestaande clips toevoegen (debug-build):** `tools/voice/add-clips.sh <map met de clips en manifest.json>`. Ze komen in een map die git negeert.
- **Zelf maken:** met een eigen Azure Speech-resource (betaalde laag): zet `AZURE_SPEECH_KEY` en `AZURE_SPEECH_REGION` in je omgeving en draai `node tools/voice/generate.mjs` (ffmpeg nodig).
- Een publieke release (`-PpublicRelease=true`) eist clips van Azure.

Voor de iPhone moeten de clips daarna nog in een CAF-bestand: zie [ios.md](ios.md). De TestFlight-workflow doet dat zelf.

De app vermeldt onder Instellingen, Over dat de stem door AI gemaakt is.
