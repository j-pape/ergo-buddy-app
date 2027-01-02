# De stem van de coach

De coach spreekt met vooraf opgenomen clips (Azure Speech: Nederlands `nl-NL-FennaNeural`, Engels `en-GB-HollieNeural`). Die staan **niet** in deze repository. Zonder clips bouwt de app gewoon en spreekt hij met de stem van het toestel.

- De zinnen staan in `android/core/src/commonMain/kotlin/nl/ergobuddy/core/voice/` (`DutchVoicePack`, `EnglishVoicePack`; `VoiceTemplates` kiest welke zin wanneer); de lijst met clips in `tools/voice/phrases.nl.json` en `phrases.en.json`.
- Zonder de Engelse clips (bijvoorbeeld in een debug-build) spreekt de Engelse coach met de Engelse stem van de telefoon; een release met Engels eist de volledige set.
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

## De Engelse set opnemen
Nodig als de Engelse zinnen veranderen. Eén opname voor beide apps, op GitHub, zonder sleutel op je eigen pc.

1. **Starten** (vanaf `main`): `gh workflow run voice-record.yml --ref main`, of Actions, `voice-record`, Run workflow.
2. **Goedkeuren:** open de run en kies Review deployments, `release`, Approve.
3. De run neemt op (ten hoogste 45.000 tekens; de hele set is er 34.026), controleert de clips en bewaart ze in de cache waar de TestFlight-workflow ze uit haalt.
4. **Downloaden** (het artefact blijft zeven dagen): `gh run download <run-id> --name voice-en --dir ~/.ergo-buddy-voice-en` (de map moet leeg zijn of nog niet bestaan). Het run-id staat in `gh run list --workflow voice-record.yml`.
5. **Controleren en gebruiken:** `node tools/voice/verify-clips.mjs --lang en ~/.ergo-buddy-voice-en`. `build-release.sh` vindt de set daar ([release.md](release.md)).

**De controle** (`check-audio.mjs`) luistert niet, maar meet. De run faalt bij een ontbrekende, lege, stille of onleesbare clip en bij een duur die ver van de tekst af ligt; die clips gaan uit de cache, zodat de volgende run alleen die opnieuw aanvraagt. Onder `to listen to` staan clips met een opvallende duur of met oversturing: die laten de run niet falen.

**Halverwege gestopt?** Wat al opgenomen is wordt bewaard; start opnieuw en alleen het ontbrekende wordt betaald.

**De cache verdwijnt** als ze zeven dagen niet gebruikt is (regel van GitHub). Komt er zolang geen TestFlight-run, dan neemt de eerste TestFlight-run de set opnieuw op (opnieuw ongeveer 34.000 tekens). Start desnoods `voice-record` binnen die zeven dagen opnieuw: bij een volledige cache vraagt hij niets aan en telt dat als gebruik. Je eigen kopie in `~/.ergo-buddy-voice-en/` blijft gewoon staan.

Het artefact van een openbare repository kan iedereen die bij GitHub is ingelogd downloaden.

Grootte: naar de Nederlandse set geschat komt er ongeveer 7,2 MB aan `.ogg` bij. De iPhone-app bevat naast de `.ogg` ook de `.caf`, dus daar ongeveer 14,4 MB.

Voor de iPhone moeten de clips van elke taal daarna nog in een CAF-bestand: zie [ios.md](ios.md). De TestFlight-workflow doet dat zelf.

De app vermeldt onder Instellingen, Over dat de stem door AI gemaakt is.
