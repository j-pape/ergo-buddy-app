#!/usr/bin/env bash
# Bouwt de release-APK van Ergo-Buddy, controleert hem en laat zien wat je gaat delen. Een opdracht, vanuit de hoofdmap van de repository.
#
#   tools/release/build-release.sh                       tester-versie
#   tools/release/build-release.sh --version 0.2.0       versienaam (de versiecode volgt eruit: major*1.000.000 + minor*10.000 + patch*100 + herbouw)
#   tools/release/build-release.sh --build 1             herbouw van dezelfde versienaam (versiecode +1; nodig als je dezelfde versie opnieuw uitgeeft)
#   tools/release/build-release.sh --public              voor de store: faalt als de stemclips niet van Azure Speech komen (docs/voice.md)
#   tools/release/build-release.sh --allow-dirty         proefbouw met niet-vastgelegde wijzigingen (alleen voor jezelf; het bestand krijgt -DIRTY en mag niet naar testers)
#   tools/release/build-release.sh --minify              met R8 (krimpen en versluieren); nog niet bewezen veilig, zie docs/release.md
#
# Wat het controleert (en bij een fout stopt): pakketnaam, versienaam en -code, ondertekend met JOUW sleutel (niet met de debug-sleutel), niet
# debugbaar, en alleen de verwachte rechten. Daarna: versie, grootte, SHA-256 en de plaats van het bestand (release-out/).
# De sleutel haalt hij uit ~/.ergo-buddy-signing (maak hem eerst met tools/release/create-keystore.sh). Voor tests: ERGO_SIGNING_DIR=... en
# ERGO_BUILD_CMD=pad/naar/ergo-build.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SIGNING="${ERGO_SIGNING_DIR:-$HOME/.ergo-buddy-signing}"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"
VERSION=""; BUILD=0; PUBLIC=false; MINIFY=false; DIRTY_OK=false
while [ $# -gt 0 ]; do
    case "$1" in
        --version) VERSION="$2"; shift 2 ;;
        --build) BUILD="$2"; shift 2 ;;
        --public) PUBLIC=true; shift ;;
        --minify) MINIFY=true; shift ;;
        --allow-dirty) DIRTY_OK=true; shift ;;
        *) echo "Onbekende optie: $1" >&2; exit 2 ;;
    esac
done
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
CREATED_SIGN_TMP=false
cleanup() { if $CREATED_SIGN_TMP; then rm -rf "$SIGN_TMP"; fi; }
trap cleanup EXIT
trap 'cleanup; exit 130' INT
trap 'cleanup; exit 143' TERM HUP
umask 077
mkdir "$SIGN_TMP"; CREATED_SIGN_TMP=true
cp "$SIGNING"/keystore.properties "$SIGNING"/*.keystore "$SIGN_TMP/"
"$ROOT/tools/release/check-keystore.sh" "$SIGN_TMP" >/dev/null || { echo "De sleutel in $SIGNING laat zich niet openen met keystore.properties (wachtwoord of bestand klopt niet); bouwen heeft geen zin." >&2; exit 1; }

GRADLE_ARGS=(:app:assembleRelease "-PappVersion=$VERSION" "-PversionBuild=$BUILD")
$PUBLIC && GRADLE_ARGS+=("-PpublicRelease=true")
$MINIFY && GRADLE_ARGS+=("-PreleaseMinify=true")
echo "== Bouwen: versie $VERSION (code $CODE)$($PUBLIC && echo ', publieke release')$($MINIFY && echo ', met R8')"
cd "$ROOT/android"
rm -f "$APK_DIR"/*.apk
if [ -n "${ERGO_BUILD_CMD:-}" ]; then "$ERGO_BUILD_CMD" "${GRADLE_ARGS[@]}" -q
else docker compose --profile tools run --rm gradle "${GRADLE_ARGS[@]}" -q; fi
APK="$APK_DIR/app-release.apk"
[ -f "$APK" ] || { echo "FOUT: er is geen ondertekende release-APK ($APK). Staat de sleutel goed (keystore.properties)?" >&2; ls "$APK_DIR" >&2 || true; exit 1; }

echo "== Controleren"
CHECK="$("$ROOT/tools/release/check-apk.sh" "$APK" "$VERSION" "$CODE")" || { echo "De controle is NIET geslaagd; deel dit bestand niet." >&2; exit 1; }
ENGINE="geen"; [ ! -f "$ROOT/android/shared/src/commonMain/composeResources/files/voice/nl/manifest.json" ] || ENGINE="$(sed -n 's/.*"engine"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$ROOT/android/shared/src/commonMain/composeResources/files/voice/nl/manifest.json" | head -1)"
pkg="$(sed -n 's/^PKG //p' <<<"$CHECK")"; GROUPS_IN="$(sed -n 's/^GROUPS //p' <<<"$CHECK")"; PERMS="$(sed -n 's/^PERMS //p' <<<"$CHECK")"; CERT_SHA="$(sed -n 's/^CERT //p' <<<"$CHECK")"
mkdir -p "$ROOT/release-out"
SUFFIX=""; [ -z "$DIRTY" ] || SUFFIX="-DIRTY"
OUT="$ROOT/release-out/ergo-buddy-$VERSION-$CODE$SUFFIX.apk"
cp "$APK" "$OUT"
SHA="$(sha256sum "$OUT" | cut -d' ' -f1)"
SIZE="$(du -h "$OUT" | cut -f1)"
echo
echo "Controle geslaagd."
echo "  Versie:         $VERSION (code $CODE)"
echo "  Uit commit:     $COMMIT$([ -z "$DIRTY" ] || echo ' MET NIET-VASTGELEGDE WIJZIGINGEN: niet delen')"
echo "  Pakket:         $pkg, niet debugbaar"
echo "  Ondertekend:    ja, certificaat SHA-256 $CERT_SHA"
echo "  Groepen:        $GROUPS_IN (samen roeien en de link ergo-buddy.nl/groep)"
echo "  Rechten:        $PERMS"
echo "  Stemclips:      van $ENGINE$([ "$ENGINE" = edge ] && echo ' (edge-tts: alleen voor een kleine groep testers, niet voor het publiek; docs/voice.md)')"
echo "  Grootte:        $SIZE"
echo "  SHA-256:        $SHA"
echo "  Bestand:        $OUT"
echo
echo "Bewaar dit certificaat-SHA-256: elke volgende versie moet hetzelfde hebben, anders kunnen telefoons de app niet bijwerken."
