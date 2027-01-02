#!/bin/sh
# Copies the recorded coach voice into the app for a build. The clips are not part of this repository (docs/voice.md).
#   tools/voice/add-clips.sh <folder with *.ogg and manifest.json> [nl|en]     (default nl)
set -eu
source=${1:?usage: add-clips.sh <folder with the clips and manifest.json> [nl|en]}
language=${2:-nl}
case $language in nl | en) ;; *) echo "unknown language $language (nl or en)" >&2; exit 1 ;; esac
[ -f "$source/manifest.json" ] || { echo "no manifest.json in $source" >&2; exit 1; }
target=$(cd "$(dirname "$0")/../.." && pwd)/android/shared/src/commonMain/composeResources/files/voice/$language
rm -rf "$target"
mkdir -p "$target"
cp "$source"/*.ogg "$source/manifest.json" "$target/"
echo "$(ls "$target"/*.ogg | wc -l) clips added ($language)"
