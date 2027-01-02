#!/bin/sh
# Prints YES or NO: the switch for English of the Release build of the iPhone app (ERGO_ENGLISH_ENABLED in project.yml), for the workflows.
#   sh iosApp/tools/english-switch.sh [<project.yml>]
set -eu
file=${1:-$(dirname "$0")/../project.yml}
value=$(awk '/^ +Release:[ \t]*$/ { release = 1; next } release && /ERGO_ENGLISH_ENABLED:/ { gsub(/^[^:]*:[ \t]*"?|"?[ \t]*(#.*)?$/, ""); print; exit }' "$file")
case $value in
    YES | NO) echo "$value" ;;
    *) echo "no ERGO_ENGLISH_ENABLED of YES or NO for Release in $file" >&2; exit 1 ;;
esac
