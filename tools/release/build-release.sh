#!/usr/bin/env bash
# Bouwt de release van Ergo-Buddy, controleert hem en laat zien wat je gaat delen: de APK (ergo-buddy.nl) en de app bundle (AAB, voor Google Play),
# met dezelfde versie. Een opdracht, vanuit de hoofdmap van de repository.
#
#   tools/release/build-release.sh                       tester-versie
#   tools/release/build-release.sh --version 0.2.0       versienaam (de versiecode volgt eruit: major*1.000.000 + minor*10.000 + patch*100 + herbouw)
#   tools/release/build-release.sh --build 1             herbouw van dezelfde versienaam (versiecode +1; nodig als je dezelfde versie opnieuw uitgeeft)
#   tools/release/build-release.sh --public              voor de store: faalt als de stemclips niet van Azure Speech komen (docs/voice.md)
#   tools/release/build-release.sh --allow-dirty         proefbouw met niet-vastgelegde wijzigingen (alleen voor jezelf; het bestand krijgt -DIRTY en mag niet naar testers)
#   tools/release/build-release.sh --clips <map>         map met de Nederlandse stemclips (*.ogg en manifest.json)
#   tools/release/build-release.sh --clips-en <map>      map met de Engelse stemclips
#   tools/release/build-release.sh --no-schedules        zonder schema's (standaard zitten ze erin, vanaf 0.5.0)
#   tools/release/build-release.sh --no-games            zonder de games (standaard zitten ze erin, vanaf 0.7.0); --race mag nog, maar doet niets meer
#   tools/release/build-release.sh --no-english          zonder Engels: altijd Nederlands (standaard zit Engels erin, vanaf 0.8.0; --english mag nog)
#   tools/release/build-release.sh --minify              met R8 (krimpen en versluieren); nog niet bewezen veilig, zie docs/release.md
#
# Wat het controleert (en bij een fout stopt): pakketnaam, versienaam en -code, ondertekend met JOUW sleutel (niet met de debug-sleutel), niet
# debugbaar, en alleen de verwachte rechten. Daarna: versie, grootte, SHA-256 en de plaats van het bestand (release-out/).
# De sleutel haalt hij uit ~/.ergo-buddy-signing (maak hem eerst met tools/release/create-keystore.sh). Staat er ook een aparte uploadsleutel voor
# Google Play in ~/.ergo-buddy-upload (docs/release.md), dan is de AAB daarmee ondertekend, anders met dezelfde sleutel als de APK.
# De stemclips staan niet in de repository. Hij haalt ze uit ~/.ergo-buddy-voice (of --clips <map>), zet ze alleen voor de bouw in de app en haalt ze
# daarna weer weg. Staan ze al in de app-map (tools/voice/add-clips.sh), dan gebruikt hij die. Zonder clips, of met clips die niet bij de zinnenlijst
# horen, stopt hij. Azure is hierbij niet nodig. Vraagt node en ffprobe.
# De Engelse clips komen uit ~/.ergo-buddy-voice-en (of --clips-en <map>) en de set moet compleet zijn; met --no-english kijkt hij daar niet naar.
# Voor tests: ERGO_SIGNING_DIR=..., ERGO_UPLOAD_SIGNING_DIR=..., ERGO_CLIPS_DIR=..., ERGO_CLIPS_EN_DIR=... en ERGO_BUILD_CMD=pad/naar/ergo-build.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SIGNING="${ERGO_SIGNING_DIR:-$HOME/.ergo-buddy-signing}"
UPLOAD="${ERGO_UPLOAD_SIGNING_DIR:-$HOME/.ergo-buddy-upload}"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"
VERSION=""; BUILD=0; SCHEDULES=true; GAMES=true; ENGLISH=true; PUBLIC=false; MINIFY=false; DIRTY_OK=false; CLIPS_GIVEN="${ERGO_CLIPS_DIR:-}"; CLIPS_EN_GIVEN="${ERGO_CLIPS_EN_DIR:-}"
while [ $# -gt 0 ]; do
    case "$1" in
        --version) VERSION="$2"; shift 2 ;;
        --build) BUILD="$2"; shift 2 ;;
        --public) PUBLIC=true; shift ;;
        --minify) MINIFY=true; shift ;;
        --no-schedules) SCHEDULES=false; shift ;;
        --no-games) GAMES=false; shift ;;
        --english) shift ;; # English is on by default; kept so that an old command line still works
        --no-english) ENGLISH=false; shift ;;
        --race) shift ;; # the games are on by default; kept so that an old command line still works
        --clips) CLIPS_GIVEN="$2"; shift 2 ;;
        --clips-en) CLIPS_EN_GIVEN="$2"; shift 2 ;;
        --allow-dirty) DIRTY_OK=true; shift ;;
        *) echo "Onbekende optie: $1" >&2; exit 2 ;;
    esac
done
VOICE="$ROOT/android/shared/src/commonMain/composeResources/files/voice"
CLIPS="${CLIPS_GIVEN:-$HOME/.ergo-buddy-voice}"
# English: only with --english, and then the whole set. Without it no English clip is looked for, and none may be in the app.
LANGS="nl"; CLIPS_EN=""
if $ENGLISH; then
    LANGS="nl en"
    if [ -e "$VOICE" ]; then
        [ -z "$CLIPS_EN_GIVEN" ] || { echo "De clips staan al in de app ($VOICE); haal die map zelf weg of geef geen --clips-en." >&2; exit 1; }
        [ -f "$VOICE/en/manifest.json" ] || { echo "Engels staat aan, maar er zijn geen Engelse stemclips in de app ($VOICE/en); niet gebouwd (docs/voice.md)." >&2; exit 1; }
    else
        CLIPS_EN="${CLIPS_EN_GIVEN:-$HOME/.ergo-buddy-voice-en}"
        [ -f "$CLIPS_EN/manifest.json" ] || { echo "Engels staat aan, maar er zijn geen Engelse stemclips in $CLIPS_EN; niet gebouwd (docs/voice.md). Zet ze daar, of geef --clips-en <map>." >&2; exit 1; }
        CLIPS_EN="$(cd "$CLIPS_EN" && pwd)"
    fi
else
    [ ! -e "$VOICE/en" ] || { echo "Engels staat uit, maar er staan Engelse stemclips in de app; haal $VOICE/en weg of bouw zonder --no-english." >&2; exit 1; }
fi
if [ -e "$VOICE" ]; then
    [ -z "$CLIPS_GIVEN" ] || { echo "De clips staan al in de app ($VOICE); haal die map zelf weg of geef geen --clips." >&2; exit 1; }
    CLIPS=""
else
    [ -f "$CLIPS/manifest.json" ] || { echo "Geen stemclips gevonden in $CLIPS (docs/voice.md). Zet ze daar, of geef --clips <map>." >&2; exit 1; }
    CLIPS="$(cd "$CLIPS" && pwd)"
fi
[ -f "$SIGNING/keystore.properties" ] || { echo "Geen sleutel gevonden in $SIGNING. Maak hem eerst met tools/release/create-keystore.sh." >&2; exit 1; }
# the version that the code says, unless one is given
DEFAULT_VERSION="$(sed -n 's/^val appVersion = .*?: "\([0-9.]*\)".*/\1/p' "$ROOT/android/app/build.gradle.kts")"
VERSION="${VERSION:-$DEFAULT_VERSION}"
[[ "$VERSION" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]] || { echo "Versie moet de vorm 1.2.3 hebben (kreeg '$VERSION')." >&2; exit 2; }
CODE=$(( BASH_REMATCH[1] * 1000000 + BASH_REMATCH[2] * 10000 + BASH_REMATCH[3] * 100 + BUILD ))
APK_DIR="$ROOT/android/app/build/outputs/apk/release"

# a release comes from a clean, committed state: what testers get must be reproducible from one commit
cd "$ROOT"
DIRTY="$(git status --porcelain --untracked-files=all)"
COMMIT="$(git rev-parse --short HEAD) $(git log -1 --format=%s) [$(git rev-parse --abbrev-ref HEAD)]"
if [ -n "$DIRTY" ]; then
    if $DIRTY_OK; then echo "WAARSCHUWING: er zijn niet-vastgelegde wijzigingen; dit is een proefbouw en mag niet naar testers." >&2
    else
        echo "Er zijn wijzigingen die niet zijn vastgelegd (git commit):" >&2; echo "$DIRTY" | head -10 >&2
        echo "Een release moet uit een schone, vastgelegde stand komen. Leg ze vast, of gebruik --allow-dirty voor een proefbouw (niet voor testers)." >&2
        exit 1
    fi
fi

# the signing files go into android/signing (ignored by git) for the build only. That folder is ours only when we made it: a folder that is already there
# (somebody else's files, or the remains of an interrupted build) is never used or deleted
SIGN_TMP="$ROOT/android/signing"
if [ -e "$SIGN_TMP" ]; then
    echo "De map $SIGN_TMP bestaat al; die is niet van dit script en ik verwijder hem niet." >&2
    echo "Kijk wat erin staat en verplaats of verwijder hem zelf; blijkt het een sleutel te zijn, bewaar die dan eerst." >&2
    exit 1
fi
CREATED_SIGN_TMP=false; ADDED_CLIPS=false
cleanup() {
    if $CREATED_SIGN_TMP; then rm -rf "$SIGN_TMP"; fi
    if $ADDED_CLIPS; then rm -rf "$VOICE"; fi
}
trap cleanup EXIT
trap 'cleanup; exit 130' INT
trap 'cleanup; exit 143' TERM HUP
umask 077
mkdir "$SIGN_TMP"; CREATED_SIGN_TMP=true
cp "$SIGNING"/keystore.properties "$SIGNING"/*.keystore "$SIGN_TMP/"
"$ROOT/tools/release/check-keystore.sh" "$SIGN_TMP" >/dev/null || { echo "De sleutel in $SIGNING laat zich niet openen met keystore.properties (wachtwoord of bestand klopt niet); bouwen heeft geen zin." >&2; exit 1; }

if [ -n "$CLIPS" ]; then ADDED_CLIPS=true; "$ROOT/tools/voice/add-clips.sh" "$CLIPS" >/dev/null; fi
if [ -n "$CLIPS_EN" ]; then "$ROOT/tools/voice/add-clips.sh" "$CLIPS_EN" en >/dev/null; fi
CLIP_COUNT=0; CLIPS_PER_LANGUAGE=""
for language in $LANGS; do
    node "$ROOT/tools/voice/verify-clips.mjs" --lang "$language" "$VOICE/$language" || { echo "De stemclips ($language) horen niet bij deze versie van de zinnen of zijn niet compleet (docs/voice.md); niet gebouwd." >&2; exit 1; }
    count="$(find "$VOICE/$language" -name '*.ogg' | wc -l)"
    CLIP_COUNT=$((CLIP_COUNT + count)); CLIPS_PER_LANGUAGE="$CLIPS_PER_LANGUAGE${CLIPS_PER_LANGUAGE:+ + }$count $language"
done

GRADLE_ARGS=("-PappVersion=$VERSION" "-PversionBuild=$BUILD" "-PschedulesEnabled=$SCHEDULES" "-PraceEnabled=$GAMES" "-PenglishEnabled=$ENGLISH")
$PUBLIC && GRADLE_ARGS+=("-PpublicRelease=true")
$MINIFY && GRADLE_ARGS+=("-PreleaseMinify=true")
echo "== Bouwen: versie $VERSION (code $CODE)$($PUBLIC && echo ', publieke release')$($MINIFY && echo ', met R8'), Engels $($ENGLISH && echo aan || echo uit)"
gradle() {
    if [ -n "${ERGO_BUILD_CMD:-}" ]; then "$ERGO_BUILD_CMD" "$@" "${GRADLE_ARGS[@]}" -q
    else docker compose --profile tools run --rm gradle "$@" "${GRADLE_ARGS[@]}" -q; fi
}
cd "$ROOT/android"
rm -f "$APK_DIR"/*.apk
if [ -f "$UPLOAD/keystore.properties" ]; then
    # first the APK with the app key; then the upload key takes its place in the temporary folder and the bundle is signed with that
    gradle :app:assembleRelease
    "$ROOT/tools/release/check-keystore.sh" "$UPLOAD" >/dev/null || { echo "De uploadsleutel in $UPLOAD laat zich niet openen met keystore.properties." >&2; exit 1; }
    cp "$UPLOAD"/keystore.properties "$UPLOAD"/*.keystore "$SIGN_TMP/"
    AAB_KEY_DIR="$UPLOAD"
    gradle :app:bundleRelease
else
    AAB_KEY_DIR="$SIGNING"
    gradle :app:assembleRelease :app:bundleRelease
fi
APK="$APK_DIR/app-release.apk"
AAB="$ROOT/android/app/build/outputs/bundle/release/app-release.aab"
[ -f "$APK" ] || { echo "FOUT: er is geen ondertekende release-APK ($APK). Staat de sleutel goed (keystore.properties)?" >&2; ls "$APK_DIR" >&2 || true; exit 1; }
[ -f "$AAB" ] || { echo "FOUT: er is geen app bundle ($AAB)." >&2; exit 1; }

echo "== Controleren"
CHECK="$("$ROOT/tools/release/check-apk.sh" "$APK" "$VERSION" "$CODE")" || { echo "De controle is NIET geslaagd; deel dit bestand niet." >&2; exit 1; }
AAB_KEY_SHA="$("$ROOT/tools/release/check-keystore.sh" "$AAB_KEY_DIR")"
AAB_CHECK="$("$ROOT/tools/release/check-aab.sh" "$AAB" "$VERSION" "$CODE" "$AAB_KEY_SHA")" || { echo "De controle van de app bundle is NIET geslaagd; upload hem niet." >&2; exit 1; }
APK_CLIPS="$(python3 -I -c 'import sys,zipfile; print(sum(1 for n in zipfile.ZipFile(sys.argv[1]).namelist() if "/files/voice/" in n and n.endswith(".ogg")))' "$APK")"
[ "$APK_CLIPS" = "$CLIP_COUNT" ] || { echo "FOUT: in de APK zitten $APK_CLIPS van de $CLIP_COUNT stemclips; deel dit bestand niet." >&2; exit 1; }
AAB_CLIPS="$(sed -n 's/^ASSETS [0-9]* VOICE \([0-9]*\) .*/\1/p' <<<"$AAB_CHECK")"
[ "$AAB_CLIPS" = "$CLIP_COUNT" ] || { echo "FOUT: uit de bundle krijgt een telefoon $AAB_CLIPS van de $CLIP_COUNT stemclips; upload hem niet." >&2; exit 1; }
ENGINE="$(for language in $LANGS; do echo "$(sed -n 's/.*"engine"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$VOICE/$language/manifest.json" | head -1)"; done | sort -u | paste -sd+)"
ON_MAIN="nee (geen release voor anderen)"; ! git -C "$ROOT" merge-base --is-ancestor HEAD origin/main 2>/dev/null || ON_MAIN=ja
pkg="$(sed -n 's/^PKG //p' <<<"$CHECK")"; GROUPS_IN="$(sed -n 's/^GROUPS //p' <<<"$CHECK")"; SCHEDULES_IN="$(sed -n 's/^SCHEDULES //p' <<<"$CHECK")"; GAMES_IN="$(sed -n 's/^GAMES //p' <<<"$CHECK")"; ENGLISH_IN="$(sed -n 's/^ENGLISH //p' <<<"$CHECK")"; PERMS="$(sed -n 's/^PERMS //p' <<<"$CHECK")"; CERT_SHA="$(sed -n 's/^CERT //p' <<<"$CHECK")"
WANT_SCHEDULES="nee"; ! $SCHEDULES || WANT_SCHEDULES="ja"
[ "$SCHEDULES_IN" = "$WANT_SCHEDULES" ] || { echo "FOUT: de APK zegt SCHEDULES $SCHEDULES_IN, maar de bouw vroeg om $WANT_SCHEDULES; niet delen." >&2; exit 1; }
WANT_GAMES="nee"; ! $GAMES || WANT_GAMES="ja"
[ "$GAMES_IN" = "$WANT_GAMES" ] || { echo "FOUT: de APK zegt GAMES $GAMES_IN, maar de bouw vroeg om $WANT_GAMES; niet delen." >&2; exit 1; }
WANT_ENGLISH="nee"; ! $ENGLISH || WANT_ENGLISH="ja"
[ "$ENGLISH_IN" = "$WANT_ENGLISH" ] || { echo "FOUT: de APK zegt ENGLISH $ENGLISH_IN, maar de bouw vroeg om $WANT_ENGLISH; niet delen." >&2; exit 1; }
# the bundle is what Google Play gives to phones: it must say the same as the APK
for part in GROUPS SCHEDULES GAMES ENGLISH; do
    in_apk="$(sed -n "s/^$part //p" <<<"$CHECK")"; in_aab="$(sed -n "s/^$part //p" <<<"$AAB_CHECK")"
    [ "$in_apk" = "$in_aab" ] || { echo "FOUT: de bundle zegt $part $in_aab, de APK $in_apk; niet delen." >&2; exit 1; }
done
# a store build has everything: groups, schedules and games, unless one was switched off with an option on purpose
if $PUBLIC; then
    [ "$GROUPS_IN" = "ja" ] || { echo "FOUT: een publieke bouw zonder groepen; niet delen." >&2; exit 1; }
    ! $SCHEDULES || [ "$SCHEDULES_IN" = "ja" ] || { echo "FOUT: een publieke bouw zonder schema's; niet delen." >&2; exit 1; }
    ! $GAMES || [ "$GAMES_IN" = "ja" ] || { echo "FOUT: een publieke bouw zonder games; niet delen." >&2; exit 1; }
fi
mkdir -p "$ROOT/release-out"
SUFFIX=""; [ -z "$DIRTY" ] || SUFFIX="-DIRTY"
OUT="$ROOT/release-out/ergo-buddy-$VERSION-$CODE$SUFFIX.apk"
cp "$APK" "$OUT"
OUT_AAB="$ROOT/release-out/ergo-buddy-$VERSION-$CODE$SUFFIX.aab"
cp "$AAB" "$OUT_AAB"
SHA="$(sha256sum "$OUT" | cut -d' ' -f1)"
SIZE="$(du -h "$OUT" | cut -f1)"
echo
echo "Controle geslaagd."
echo "  Versie:         $VERSION (code $CODE)"
echo "  Op main:        $ON_MAIN"
echo "  Uit commit:     $COMMIT$([ -z "$DIRTY" ] || echo ' MET NIET-VASTGELEGDE WIJZIGINGEN: niet delen')"
echo "  Pakket:         $pkg, niet debugbaar"
echo "  Ondertekend:    ja, certificaat SHA-256 $CERT_SHA"
echo "  Groepen:        $GROUPS_IN (samen roeien en de link ergo-buddy.nl/groep)"
echo "  Schema's:       $SCHEDULES_IN (van de website en via je account)"
echo "  Games:          $GAMES_IN (Race, Slingshot, Bingo, Bergop, Schatduiken, Touwtrekken, Commando)"
echo "  Engels:         $ENGLISH_IN$([ "$ENGLISH_IN" = ja ] && echo ' (ErgMate, Instellingen > Taal)' || echo ' (altijd Nederlands, naam Ergo-Buddy)')"
echo "  Rechten:        $PERMS"
echo "  Stemclips:      $CLIP_COUNT ($CLIPS_PER_LANGUAGE), van $ENGINE$([[ "$ENGINE" == *edge* ]] && echo ' (edge-tts: alleen voor een kleine groep testers, niet voor het publiek; docs/voice.md)')"
echo "  Grootte:        $SIZE"
echo "  SHA-256:        $SHA"
echo "  Bestand:        $OUT"
echo "  Voor Play:      $OUT_AAB"
if [ "$AAB_KEY_DIR" = "$UPLOAD" ]; then echo "                  ondertekend met de uploadsleutel, certificaat SHA-256 $AAB_KEY_SHA"
else echo "                  ondertekend met dezelfde sleutel als de APK"; fi
echo
echo "Bewaar dit certificaat-SHA-256: elke volgende versie moet hetzelfde hebben, anders kunnen telefoons de app niet bijwerken."
