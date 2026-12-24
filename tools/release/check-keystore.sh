#!/usr/bin/env bash
# Opent de sleutel in de map $1 zoals de Gradle-build dat doet (CheckKeystore.java) en drukt de SHA-256 van het certificaat af (kleine letters, zonder dubbele
# punten). Faalt met een melding als dat niet lukt. Gebruikt Java op deze pc, anders het Docker-image van de build.
set -euo pipefail
DIR="$(readlink -f "$1")"
HERE="$(cd "$(dirname "$0")" && pwd)"
IMAGE="${ERGO_BUILD_IMAGE:-ergo-buddy-android-build}"
if command -v java >/dev/null 2>&1; then java "$HERE/CheckKeystore.java" "$DIR"
else docker run --rm -u "$(id -u):$(id -g)" -v "$DIR":/signing:ro -v "$HERE/CheckKeystore.java":/c/CheckKeystore.java:ro --entrypoint java "$IMAGE" /c/CheckKeystore.java /signing; fi
