#!/bin/bash
# Prints the version a build gets, from the release tags and the version in gradle.properties.
#
#   main  the first release of that version, then its next patch: 0.1.0, 0.1.1, 0.1.2 ...
#   dev   a pre-release of whatever main would release next: 0.1.1-dev.42
#   ci    a build that is never released: 0.1.1-ci.42
#
# To start a new minor or major version, change it in gradle.properties.
# Usage: tools/next-version.sh <main|dev|ci> [build number]
set -euo pipefail

channel=$1
build=${2:-0}
cd "$(dirname "$0")/.."

base=$(sed -n 's/^version=//p' gradle.properties)
if ! [[ $base =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
    echo "version in gradle.properties must look like 1.2.3, not '$base'" >&2
    exit 1
fi
line="${BASH_REMATCH[1]}.${BASH_REMATCH[2]}"
patch=${BASH_REMATCH[3]}

while read -r tag; do
    if [[ $tag =~ ^v${line//./\\.}\.([0-9]+)$ ]] && ((BASH_REMATCH[1] >= patch)); then
        patch=$((BASH_REMATCH[1] + 1))
    fi
done < <(git tag --list "v$line.*")

case $channel in
    main) echo "$line.$patch" ;;
    dev | ci) echo "$line.$patch-$channel.$build" ;;
    *)
        echo "unknown channel '$channel'" >&2
        exit 1
        ;;
esac
