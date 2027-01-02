# De stem van de coach

De coach spreekt met vooraf opgenomen clips (Azure Speech: Nederlands `nl-NL-FennaNeural`, Engels `en-GB-HollieNeural`). Die staan **niet** in deze repository. Zonder clips bouwt de app gewoon en spreekt hij met de stem van het toestel.

- De zinnen staan in `android/core/src/commonMain/kotlin/nl/ergobuddy/core/voice/` (`DutchVoicePack`, `EnglishVoicePack`; `VoiceTemplates` kiest welke zin wanneer); de lijst met clips in `tools/voice/phrases.nl.json` en `phrases.en.json`.
- Engels is nog niet opgenomen: tot dan spreekt de Engelse coach met de Engelse stem van de telefoon.
- **Voor een release:** zet de Nederlandse clips in `~/.ergo-buddy-voice/` en de Engelse in `~/.ergo-buddy-voice-en/`; `tools/release/build-release.sh` gebruikt ze daar vandaan ([release.md](release.md)).
- **Bestaande clips toevoegen (debug-build):** `tools/voice/add-clips.sh <map met de clips en manifest.json> [nl|en]`. Ze komen in een map die git negeert.
- **Zelf maken:** met een eigen Azure Speech-resource (betaalde laag): zet `AZURE_SPEECH_KEY` en `AZURE_SPEECH_REGION` in je omgeving en draai `node tools/voice/record.mjs nl` of `en` (ffmpeg nodig).
- Een publieke release (`-PpublicRelease=true`) eist clips van Azure.

## Per taal
| | Nederlands | Engels |
|---|---|---|
| Instellingen | `voice.config.json` | `voice.config.en.json` |
| Zinnenlijst | `phrases.nl.json` | `phrases.en.json` |
| Clips in de app | `files/voice/nl` | `files/voice/en` |
| Cache | `tools/voice/.cache` | `tools/voice/.cache-en` |
| Hele set (1311 / 1578 clips) | 66.996 tekens | 34.026 tekens |
| Grens van `record.mjs` | 80.000 tekens | 45.000 tekens |

`record.mjs` telt eerst wat er aangevraagd moet worden (wat al in de cache zit niet) en verstuurt boven de grens niets (`--max-chars` verhoogt haar). Alleen tellen, zonder sleutel: `node tools/voice/record.mjs --dry-run`. Het renderen zelf doet `generate.mjs`: voor Nederlands ongewijzigd, voor Engels een kopie met de Engelse instellingen die `record.mjs` ernaast zet. `generate.mjs` blijft zo gelijk; zijn hash hoort bij de sleutel van de Nederlandse cache in CI, dus wie het wijzigt geeft die cache een nieuwe sleutel (de oude clips komen dan nog terug via `restore-keys`, zolang de cache bestaat; GitHub ruimt een cache op die zeven dagen niet gebruikt is).

## Wat Azure rekent
Volgens [Billable characters](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/text-to-speech#billable-characters) telt alles in de aanvraag mee, ook opmaak, behalve de tags `<speak>` en `<voice>`. Daarom stuurt Engels bij tempo `+0%` geen `<prosody>` mee: alleen de tekst telt. Nederlands stuurt het wel (ongeveer 30 tekens per zin); dat blijft zo zolang er niets opnieuw opgenomen wordt. De gratis laag (F0) geeft 0,5 miljoen tekens per maand ([prijzen](https://azure.microsoft.com/en-us/pricing/details/speech/)), maar die gebruiken we niet: de rechten op het geluid gelden alleen voor de betaalde laag (zie de kop van `generate.mjs`).

## De Engelse set opnemen (na akkoord op de proef)
1. `node tools/voice/record.mjs en --dry-run`, daarna met de sleutel `node tools/voice/record.mjs en`.
2. Bewaar de set buiten de repository: `mv android/shared/src/commonMain/composeResources/files/voice/en ~/.ergo-buddy-voice-en`.
3. Controleren: `node tools/voice/verify-clips.mjs --lang en ~/.ergo-buddy-voice-en`.
4. Daarna Engels aanzetten ([release.md](release.md)). De TestFlight-workflow neemt Engels dan zelf op, in een eigen cache; dat is een tweede opname van dezelfde zinnen.

Grootte: naar de Nederlandse set geschat komt er ongeveer 7,2 MB aan `.ogg` bij. De iPhone-app bevat naast de `.ogg` ook de `.caf`, dus daar ongeveer 14,4 MB.

Voor de iPhone moeten de clips van elke taal daarna nog in een CAF-bestand: zie [ios.md](ios.md). De TestFlight-workflow doet dat zelf.

De app vermeldt onder Instellingen, Over dat de stem door AI gemaakt is.

## Engelse proef (twintig zinnen)
Voor de hele Engelse set wordt opgenomen, eerst de twintig proefzinnen beluisteren: Actions, `voice-trial`, Run workflow (vanaf `main`), goedkeuren. Daarna het artefact `voice-trial-en` downloaden: `line-01.mp3` t/m `line-20.mp3`, opgebouwd uit losse opnames zoals de app ze achter elkaar zet, met `lines.txt` erbij (`|` is een naad, `/` een pauze). De workflow meldt vooraf het aantal tekens (ruim onder de 3000) en verstuurt niets boven die grens. Er wordt niets vastgelegd in de repository.

Lokaal tellen zonder sleutel: `node tools/voice/trial.mjs --out <map> --dry-run`. De zinnen staan in `tools/voice/trial.en.json`; `TrialLinesTest` houdt ze gelijk aan de coach (`-PexportPhrases=true`).
