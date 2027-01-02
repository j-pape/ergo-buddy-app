#!/usr/bin/env bash
# Controleert een APK die gedeeld gaat worden: pakketnaam, versienaam en -code, geldige handtekening (niet de debug-sleutel), niet debugbaar en alleen
# verwachte rechten. Gebruik: tools/release/check-apk.sh <apk> <versienaam> <versiecode>
# Op de tweede regel staat of groepen (samen roeien) in de APK zitten: "GROUPS ja|nee"; daarna of schema's (van de website en via het account) erin zitten: "SCHEDULES ja|nee"; daarna of de games erin zitten: "GAMES ja|nee"; daarna of Engels aan staat: "ENGLISH ja|nee".
# Stopt met een foutmelding (en exitcode 1) bij een afwijking; anders staat op de laatste regel "CERT <sha256>" en op de eerste "PERMS <lijst>".
set -uo pipefail
APK="$(readlink -f "$1")"; VERSION="$2"; CODE="$3"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"
REPORT="$(docker run --rm -v "$(dirname "$APK")":/apk:ro --entrypoint bash "$IMAGE" -c '
    BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
    "$BT/aapt2" dump badging "/apk/$0"
    echo "---PERMISSIONS"
    "$BT/aapt2" dump permissions "/apk/$0"
    echo "---RESOURCES"
    "$BT/aapt2" dump resources "/apk/$0" | grep -A2 "bool/groups_enabled"
    echo "---SCHEDULES"
    "$BT/aapt2" dump resources "/apk/$0" | grep -A2 "bool/schedules_enabled"
    echo "---GAMES"
    "$BT/aapt2" dump resources "/apk/$0" | grep -A2 "bool/games_enabled"
    echo "---ENGLISH"
    "$BT/aapt2" dump resources "/apk/$0" | grep -A2 "bool/english_enabled"
    echo "---MANIFEST"
    "$BT/aapt2" dump xmltree "/apk/$0" --file AndroidManifest.xml
    echo "---CERTS"
    "$BT/apksigner" verify --verbose --print-certs "/apk/$0" 2>&1' "$(basename "$APK")" 2>&1)" || { echo "$REPORT" >&2; echo "FOUT: de controle zelf faalde" >&2; exit 1; }
FAILED=0
fail() { echo "FOUT: $1" >&2; FAILED=1; }
badging="${REPORT%%---PERMISSIONS*}"; rest="${REPORT#*---PERMISSIONS}"; perms="${rest%%---RESOURCES*}"; rest="${rest#*---RESOURCES}"; res="${rest%%---MANIFEST*}"; rest="${rest#*---MANIFEST}"; manifest="${rest%%---CERTS*}"; certs="${rest#*---CERTS}"
pkg="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badging")"
vcode="$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging" | head -1)"
vname="$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$badging" | head -1)"
[ "$pkg" = "nl.ergobuddy" ] || fail "pakketnaam is '$pkg', verwacht nl.ergobuddy"
[ "$vcode" = "$CODE" ] || fail "versiecode is '$vcode', verwacht $CODE"
[ "$vname" = "$VERSION" ] || fail "versienaam is '$vname', verwacht $VERSION"
grep -q "application-debuggable" <<<"$badging" && fail "de APK is debugbaar"
grep -q "^Verifies" <<<"$certs" || fail "de handtekening klopt niet:\n$certs"
grep -qE "Verified using v[23] scheme .*: true" <<<"$certs" || fail "geen v2- of v3-handtekening (alle telefoons vanaf Android 10 eisen er een)"
grep -qi "Android Debug" <<<"$certs" && fail "ondertekend met de debug-sleutel"
ALLOWED="android.permission.INTERNET android.permission.FOREGROUND_SERVICE android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE android.permission.POST_NOTIFICATIONS android.permission.BLUETOOTH_SCAN android.permission.BLUETOOTH_CONNECT android.permission.BLUETOOTH android.permission.BLUETOOTH_ADMIN android.permission.ACCESS_FINE_LOCATION nl.ergobuddy.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
for p in $(sed -n "s/^uses-permission[^:]*: name='\([^']*\)'.*/\1/p" <<<"$perms"); do
    case " $ALLOWED " in *" $p "*) ;; *) fail "onverwacht recht: $p" ;; esac
done
# the only foreground service is the one that keeps a real rowing machine connected (connectedDevice = 0x10); Play refused the other type
types="$(sed -n 's/.*:foregroundServiceType([^)]*)=//p' <<<"$manifest" | tr '\n' ' ')"
[ "$types" = "0x00000010 " ] || [ "$types" = "16 " ] || fail "voorgrondservice van een ander type dan alleen connectedDevice: '$types'"
echo "PERMS $(sed -n "s/^uses-permission[^:]*: name='android.permission.\([^']*\)'.*/\1/p" <<<"$perms" | tr '\n' ' ')"
res_groups="${res%%---SCHEDULES*}"; res_after="${res#*---SCHEDULES}"; res_schedules="${res_after%%---GAMES*}"; res_games="${res_after#*---GAMES}"; res_english="${res_games#*---ENGLISH}"; res_games="${res_games%%---ENGLISH*}"
GROUPS_IN=nee; grep -qE "\(\) (true|0xffffffff)" <<<"$res_groups" && GROUPS_IN=ja
echo "GROUPS $GROUPS_IN"
SCHEDULES_IN=nee; grep -qE "\(\) (true|0xffffffff)" <<<"$res_schedules" && SCHEDULES_IN=ja
echo "SCHEDULES $SCHEDULES_IN"
GAMES_IN=nee; grep -qE "\(\) (true|0xffffffff)" <<<"$res_games" && GAMES_IN=ja
echo "GAMES $GAMES_IN"
ENGLISH_IN=nee; grep -qE "\(\) (true|0xffffffff)" <<<"$res_english" && ENGLISH_IN=ja
echo "ENGLISH $ENGLISH_IN"
echo "PKG $pkg"
CERT_SHA="$(sed -n 's/^V[0-9.]* Signer: certificate SHA-256 digest: //p' <<<"$certs" | head -1)"
echo "CERT $CERT_SHA"
[ "$FAILED" = 0 ]
