#!/usr/bin/env bash
# Maakt de sleutel (keystore) waarmee de release-APK van Ergo-Buddy wordt ondertekend. Dit draai je EEN keer, zelf, op je eigen pc.
#
# Wat dit doet: het maakt een bestand met een privésleutel in ~/.ergo-buddy-signing/ (buiten de repository, nooit in git) en een klein bestand
# keystore.properties met het wachtwoord, zodat de build-opdracht (tools/release/build-release.sh) kan ondertekenen. De sleutel komt nergens anders.
#
# BELANGRIJK: met deze sleutel ondertekent Android alle versies van de app. Raak je hem kwijt (of het wachtwoord), dan kan niemand de app meer
# bijwerken: iedereen moet dan de app verwijderen en opnieuw installeren, en raakt zijn gegevens op de telefoon kwijt. Zet na afloop dus een KOPIE van
# de hele map ~/.ergo-buddy-signing/ op een veilige plek BUITEN deze pc (versleutelde USB-stick, wachtwoordmanager, versleutelde cloudmap), en bewaar het
# wachtwoord apart in je wachtwoordmanager. Deel de sleutel nooit en zet hem nooit in een chat, mail of git-commit.
#
# Gebruik:  tools/release/create-keystore.sh
# Alleen voor tests: ERGO_SIGNING_DIR=/tijdelijke/map en ERGO_KEYSTORE_PASSWORD=... (dan geen vragen).
set -euo pipefail
umask 077
DIR="${ERGO_SIGNING_DIR:-$HOME/.ergo-buddy-signing}"
KEYSTORE_NAME="ergo-buddy-release.keystore"
ALIAS="ergo-buddy"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"

if [ -e "$DIR/$KEYSTORE_NAME" ]; then
    echo "Er bestaat al een sleutel in $DIR. Ik overschrijf hem nooit: dan zou je de oude kwijtraken." >&2
    echo "Wil je echt opnieuw beginnen, verplaats dan eerst zelf die map (en weet dat bestaande installaties dan niet meer bij te werken zijn)." >&2
    exit 1
fi

cat <<'TEXT'
Je maakt nu de ondertekeningssleutel van Ergo-Buddy.
 - Je kiest een wachtwoord (minstens 12 tekens). Schrijf het in je wachtwoordmanager.
 - De sleutel is 25 jaar geldig en komt in een map buiten de repository.
 - Straks: kopieer de map naar een veilige plek buiten deze pc. Verlies = niemand kan de app nog bijwerken.
TEXT
echo

if [ -n "${ERGO_KEYSTORE_PASSWORD:-}" ]; then
    PASS="$ERGO_KEYSTORE_PASSWORD"
else
    while true; do
        read -r -s -p "Wachtwoord voor de sleutel: " PASS; echo
        read -r -s -p "Nog een keer: " PASS2; echo
        if [ "$PASS" != "$PASS2" ]; then echo "De twee wachtwoorden zijn niet gelijk, probeer opnieuw."; continue; fi
        if [ "${#PASS}" -lt 12 ]; then echo "Minstens 12 tekens, probeer opnieuw."; continue; fi
        if LC_ALL=C grep -q '[^ -~]' <<<"$PASS" || [[ "$PASS" == *\\* ]] || [[ "$PASS" == " "* ]] || [[ "$PASS" == *" " ]]; then
            echo "Dit wachtwoord kan niet: gebruik alleen letters, cijfers en gewone leestekens (geen backslash, geen letters met accent of andere bijzondere tekens, geen spatie aan het begin of eind). Kies een ander wachtwoord."; continue
        fi
        break
    done
fi
[ "${#PASS}" -ge 12 ] || { echo "Het wachtwoord moet minstens 12 tekens hebben." >&2; exit 1; }
# the password goes into a Java properties file that Gradle reads: a backslash, a space at the start or the end, and anything that is not plain ASCII would be
# read differently there and give a key that cannot be opened (found out only at the build), so those are refused here
if LC_ALL=C grep -q '[^ -~]' <<<"$PASS" || [[ "$PASS" == *\\* ]] || [[ "$PASS" == " "* ]] || [[ "$PASS" == *" " ]]; then
    echo "Dit wachtwoord kan niet: gebruik alleen letters, cijfers en gewone leestekens (geen backslash \\, geen letters met accent of andere bijzondere tekens, geen spatie aan het begin of eind). Kies een ander wachtwoord." >&2
    exit 1
fi
NAME="${ERGO_KEY_OWNER:-}"
if [ -z "$NAME" ]; then read -r -p "Naam voor in het certificaat (bijvoorbeeld je eigen naam) [Ergo-Buddy]: " NAME; fi
NAME="${NAME:-Ergo-Buddy}"
case "$NAME" in *[,=+\"\\\<\>\;]*) echo "Gebruik geen komma's, = + \" \\ < > of ; in de naam." >&2; exit 1 ;; esac

# everything is made in a temporary folder next to the final one and moved into place only when the key has been opened again the way Gradle does it:
# a failed try leaves nothing behind that blocks the next one, and an existing key is never touched
PARENT="$(dirname "$DIR")"
mkdir -p "$PARENT"
WORK="$(mktemp -d "$PARENT/.ergo-buddy-signing-new.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
chmod 700 "$WORK"
export ERGO_KS_PASS="$PASS"
KEYTOOL_ARGS=(-genkeypair -v -keystore "/signing/$KEYSTORE_NAME" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 9125
    -dname "CN=$NAME, O=Ergo-Buddy" -storepass:env ERGO_KS_PASS -keypass:env ERGO_KS_PASS)
if command -v keytool >/dev/null 2>&1; then
    keytool "${KEYTOOL_ARGS[@]/\/signing\//$WORK/}" >/dev/null
else
    docker image inspect "$IMAGE" >/dev/null 2>&1 || { echo "Geen keytool en geen Docker-image $IMAGE. Bouw het image eerst: cd android && docker compose --profile tools build" >&2; exit 1; }
    docker run --rm -u "$(id -u):$(id -g)" -v "$WORK":/signing -e ERGO_KS_PASS --entrypoint keytool "$IMAGE" "${KEYTOOL_ARGS[@]}" >/dev/null
fi
{
    echo "# Hoort bij ergo-buddy-release.keystore. Staat buiten de repository; nooit delen of committen."
    echo "storeFile=$KEYSTORE_NAME"
    echo "keyAlias=$ALIAS"
    echo "storePassword=$PASS"
    echo "keyPassword=$PASS"
} > "$WORK/keystore.properties"
chmod 600 "$WORK/keystore.properties" "$WORK/$KEYSTORE_NAME"
unset PASS PASS2 ERGO_KS_PASS

# the proof: read keystore.properties like Gradle and open the key with it
FINGERPRINT="$("$(dirname "$0")/check-keystore.sh" "$WORK")" || { echo "De sleutel is gemaakt maar laat zich niet openen met keystore.properties. Er is niets bewaard; probeer het opnieuw (eventueel met een ander wachtwoord)." >&2; exit 1; }

# in place: only when there is no key yet (checked at the start and again now), never over an existing one
mkdir -p "$DIR"
chmod 700 "$DIR"
[ ! -e "$DIR/$KEYSTORE_NAME" ] || { echo "Intussen is er toch een sleutel in $DIR gekomen; ik laat die staan." >&2; exit 1; }
mv -n "$WORK/$KEYSTORE_NAME" "$WORK/keystore.properties" "$DIR/"
[ -f "$DIR/$KEYSTORE_NAME" ] && [ -f "$DIR/keystore.properties" ] || { echo "Het neerzetten van de sleutel is mislukt; controleer $DIR." >&2; exit 1; }

cat <<TEXT

Klaar. De sleutel is gemaakt en gecontroleerd: hij laat zich openen met keystore.properties, zoals de build dat doet.
Vingerafdruk (SHA-256, zonder dubbele punten): $FINGERPRINT
  (dit is geen geheim; het is wat build-release.sh bij elke versie toont)
De sleutel staat in:
  $DIR/$KEYSTORE_NAME
  $DIR/keystore.properties   (bevat het wachtwoord)

DOE NU: kopieer de hele map $DIR naar een veilige plek buiten deze pc
(versleutelde USB-stick, wachtwoordmanager of versleutelde cloudmap) en bewaar het wachtwoord in je wachtwoordmanager.
Zonder die kopie kan niemand de app meer bijwerken als deze pc kapot gaat.

Daarna kun je de release bouwen met:  tools/release/build-release.sh
TEXT
