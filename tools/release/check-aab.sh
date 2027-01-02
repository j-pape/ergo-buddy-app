#!/usr/bin/env bash
# Controleert de app bundle (AAB) voor Google Play. Gebruik: tools/release/check-aab.sh <aab> <versienaam> <versiecode> <verwachte certificaat-SHA-256>
# Met bundletool (officieel van Google, vaste versie, gecontroleerd op SHA-256) maakt hij van de bundle de APK's zoals Play dat doet, ondertekend met een
# wegwerpsleutel die daarna weg is, en controleert hij:
#   - dezelfde dingen als bij de APK (check-apk.sh): pakket, versie, niet debugbaar, alleen verwachte rechten, groepen;
#   - dat de bundle met de verwachte sleutel is ondertekend (upload- of app-sleutel);
#   - dat een telefoon met een andere taal en schermdichtheid alle bestanden krijgt (teksten, stem, lettertypen);
#   - dat de native bibliotheken op 16 KB-pagina's zijn uitgelijnd (eis van Play).
# Laatste regels bij succes: "ASSETS <aantal> VOICE <aantal> FONTS <aantal>", "PERMS ...", "GROUPS ja|nee", "SCHEDULES ja|nee", "GAMES ja|nee", "ENGLISH ja|nee", "CERT <sha256>". Exitcode 1 bij een afwijking.
set -euo pipefail
AAB="$(readlink -f "$1")"; VERSION="$2"; CODE="$3"; EXPECTED="$4"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"
HERE="$(cd "$(dirname "$0")" && pwd)"
BT_VERSION=1.18.3
BT_SHA=a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29
BT_DIR="${ERGO_TOOLS_DIR:-$HOME/.cache/ergo-buddy-tools}"
BT="$BT_DIR/bundletool-all-$BT_VERSION.jar"
if [ ! -f "$BT" ]; then
    mkdir -p "$BT_DIR"
    echo "bundletool $BT_VERSION ophalen (eenmalig)..." >&2
    curl -fsSL -o "$BT.part" "https://github.com/google/bundletool/releases/download/$BT_VERSION/bundletool-all-$BT_VERSION.jar"
    mv "$BT.part" "$BT"
fi
echo "$BT_SHA  $BT" | sha256sum -c --quiet - || { echo "FOUT: $BT is niet het verwachte bestand; verwijder het zelf en probeer opnieuw." >&2; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf -- "${WORK:?}"' EXIT
docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -v "$(dirname "$AAB")":/aab:ro -v "$BT":/bt.jar:ro -v "$WORK":/out --entrypoint bash "$IMAGE" -euc '
    keytool -genkeypair -keystore /tmp/check.p12 -storetype PKCS12 -alias check -keyalg RSA -keysize 2048 -validity 2 \
        -dname CN=check -storepass checkonly -keypass checkonly >/dev/null 2>&1
    bt() { java -jar /bt.jar "$@"; }
    sign="--ks=/tmp/check.p12 --ks-pass=pass:checkonly --ks-key-alias=check --key-pass=pass:checkonly"
    bt validate --bundle="/aab/$0" >/dev/null
    keytool -J-Duser.language=en -printcert -jarfile "/aab/$0" > /out/signer.txt
    # one APK with everything, and the set of APKs that a phone with an English system, the lowest density and the oldest Android would get
    bt build-apks --bundle="/aab/$0" --output=/out/universal.apks --mode=universal $sign >/dev/null
    unzip -q /out/universal.apks universal.apk -d /out
    echo "{\"supportedAbis\":[\"arm64-v8a\"],\"supportedLocales\":[\"en-US\"],\"screenDensity\":160,\"sdkVersion\":29}" > /out/device.json
    bt build-apks --bundle="/aab/$0" --output=/out/device.apks --device-spec=/out/device.json $sign >/dev/null
    mkdir /out/device && unzip -q /out/device.apks "*.apk" -d /out/device
    "$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/zipalign" -c -P 16 4 /out/universal.apk
' "$(basename "$AAB")" || { echo "FOUT: de controle van de bundle zelf faalde" >&2; exit 1; }

# the same checks as for the APK that testers download, on what Play would make of the bundle
APK_CHECK="$("$HERE/check-apk.sh" "$WORK/universal.apk" "$VERSION" "$CODE")" || exit 1
CERT="$(sed -n 's/^[[:space:]]*SHA256: //p' "$WORK/signer.txt" | head -1 | tr -d ':' | tr 'A-F' 'a-f')"
[ -n "$CERT" ] || { echo "FOUT: de bundle is niet ondertekend" >&2; exit 1; }
[ "$CERT" = "$EXPECTED" ] || { echo "FOUT: de bundle is ondertekend met $CERT, verwacht $EXPECTED" >&2; exit 1; }

python3 -I - "$WORK" <<'PY'
import glob, struct, sys, zipfile
work = sys.argv[1]
def names(path):
    with zipfile.ZipFile(path) as z:
        return {n for n in z.namelist() if n.startswith("assets/") or n.startswith("lib/arm64-v8a/")}
everything = names(work + "/universal.apk")
device = set()
for apk in glob.glob(work + "/device/**/*.apk", recursive=True):
    device |= names(apk)
missing = sorted(everything - device)
if missing:
    sys.exit("FOUT: een telefoon krijgt niet alles; %d bestanden ontbreken, bijvoorbeeld %s" % (len(missing), missing[:5]))
voice = sum(1 for n in device if "/files/voice/" in n and n.endswith(".ogg"))
fonts = sum(1 for n in device if "/font/" in n and n.endswith(".ttf"))
strings = sum(1 for n in device if "strings" in n and n.endswith(".cvr"))
if voice < 1000 or fonts < 1 or strings < 1:
    sys.exit("FOUT: stemclips (%d), lettertypen (%d) of teksten (%d) ontbreken" % (voice, fonts, strings))
# every 64-bit library must load on a phone with 16 KB pages: its loadable segments are aligned to at least 16384
with zipfile.ZipFile(work + "/universal.apk") as z:
    for n in z.namelist():
        if not (n.startswith(("lib/arm64-v8a/", "lib/x86_64/")) and n.endswith(".so")):
            continue
        data = z.read(n)
        off, (size, count) = struct.unpack_from("<Q", data, 32)[0], struct.unpack_from("<HH", data, 54)
        for i in range(count):
            at = off + i * size
            if struct.unpack_from("<I", data, at)[0] == 1 and struct.unpack_from("<Q", data, at + 48)[0] < 16384:
                sys.exit("FOUT: %s is niet op 16 KB uitgelijnd" % n)
print("ASSETS %d VOICE %d FONTS %d" % (len(device), voice, fonts))
PY
grep -E '^(PERMS|GROUPS|SCHEDULES|GAMES|ENGLISH) ' <<<"$APK_CHECK"
echo "CERT $CERT"
