#!/bin/bash
# Downloads what the end-to-end tests need into .e2e: a Paper server, and the plugins and packages that let
# the test client join it. Everything is checked against its published SHA-256.
# Usage: tools/e2e-setup.sh <paper version>
set -euo pipefail

version=$1
root=$(cd "$(dirname "$0")/.." && pwd)
server=$root/.e2e/paper-$version
plugins=$root/tools/testbot/plugins
via=https://hangarcdn.papermc.io/plugins/ViaVersion

fetch() {
    local url=$1 sum=$2 file=$3
    if ! echo "$sum  $file" | sha256sum --check --status 2>/dev/null; then
        curl --fail --silent --show-error --location --retry 5 --output "$file" "$url"
        echo "$sum  $file" | sha256sum --check --quiet
    fi
}

mkdir -p "$server" "$plugins"
read -r url sum < <(curl --fail --silent --show-error --retry 5 \
    "https://fill.papermc.io/v3/projects/paper/versions/$version/builds/latest" \
    | jq -r '.downloads["server:default"] | "\(.url) \(.checksums.sha256)"')
fetch "$url" "$sum" "$server/paper.jar"
fetch "$via/ViaVersion/versions/5.13.2/PAPER/ViaVersion-5.13.2.jar" \
    76868b1f77c0dfafe844120ff8048e26f899b21e3e8e1653111e4ffdff7cf67e "$plugins/ViaVersion.jar"
fetch "$via/ViaBackwards/versions/5.13.2/PAPER/ViaBackwards-5.13.2.jar" \
    160582b694ceb3353bcaec726bab11570c52b5349e5dec457f2ce8263c00dc85 "$plugins/ViaBackwards.jar"
(cd "$root/tools/testbot" && npm ci --no-audit --no-fund --silent)
# Unpack the server once so that tests running side by side do not each do it.
(cd "$server" && "${JAVA:-java}" -Dpaperclip.patchonly=true -jar paper.jar > /dev/null)
echo "$server/paper.jar"
