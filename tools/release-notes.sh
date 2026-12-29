#!/bin/bash
# Prints what changed since the last release, as Markdown. A full release lists everything since the last
# full release; a pre-release lists what is new since the last build of either kind.
# Usage: tools/release-notes.sh <version>
set -euo pipefail

version=$1
cd "$(dirname "$0")/.."
exclude=()
if [[ $version != *-* ]]; then
    exclude=(--exclude='*-*')
fi
previous=$(git describe --tags --abbrev=0 --match='v[0-9]*' "${exclude[@]}" 2>/dev/null || true)

if [[ $version == *-* ]]; then
    echo "Pre-release build from the \`dev\` branch. It may be broken: do not use it on a server you care about."
    echo
fi
echo "Needs Paper $(sed -n 's/^paperVersion=\([0-9.]*\)\.build.*/\1/p' gradle.properties) or newer and Java 25."
echo "Put \`Movable-$version.jar\` in the server's \`plugins\` folder."
echo
echo "## Changes"
echo
git log --no-merges --format='- %s (%h)' ${previous:+"$previous..HEAD"}
