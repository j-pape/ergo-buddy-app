# Project instructions

Ergo-Buddy is a training app for indoor rowing (ergometer), "Zwift without the 3D world". This repository holds the apps (Android and iPhone, both in testing); the website and server are elsewhere. Plan: `PLAN.md` (Dutch).

## Language
- **English:** all code, identifiers, comments, test names, log messages, CI names, scripts, commit messages, pull requests.
- **Dutch:** user-facing app texts (Compose Resources `strings.xml`), spoken coach lines (`VoiceTemplates` in `:core`) and project documents (`docs/`, `PLAN.md`, `README.md`, `CHANGELOG.md`).

## Workflow
- Work on a branch and open a pull request against `main`; the maintainer merges.
- This repository is **public**. Never commit secrets, keys, keystores, personal data, recordings of real people or their training and health data, or server details.
- Workflows run on GitHub's own runners only: never register a machine of your own for this repository. No secrets in a workflow that runs for pull requests, and no trigger that gives a pull request from a fork the repository's rights.

## Architecture (Kotlin Multiplatform)
- `:core`: pure logic (erg parsers, workout model, live engine, motivation rules, zones, group rules). `commonMain` uses no `java.*` or `android.*`.
- `:storage`: Room KMP database and files.
- `:shared`: Compose Multiplatform screens, ViewModels, strings, platform interfaces and the demo source.
- `:app`: Android only (Bluetooth, speech, foreground service, keep-awake). The workout screen is forced to landscape.

## Network
- The app uses the internet for three things only: the optional account (sync), group workouts, and the anonymous usage counts (`contracts/usage/`). The counts are only kept and sent after the rower said yes, carry no account, token, installation id, platform, version or time, and are removed from the file before they are sent. `NetworkAccessTest` and `UsageTrackerTest` hold the app to that; a fourth purpose means extending them in the same pull request.

## Kotlin/Native pitfalls in common code
- No `,` or `()` in backtick test names; no `Math.`, `String.format`, `toByteArray()` (use `encodeToByteArray()`), `System.*` or `java.*`.

## Data integrity
- Never change the database schema without a Room migration and an exported schema; user data must survive updates.

## Shared contracts
- `contracts/` is shared with the website. Changing a format means changing its examples and fixtures in the same pull request.
