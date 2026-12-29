#!/bin/bash
# Runs one test suite against real Paper servers, downloading whatever it needs. See docs/TESTING.md.
# Usage: tools/test.sh <integration|e2e|performance> [paper version]
# ONLY=<text> runs just the scenarios with that text in their name.
# Builds the plugin, unless MOVABLE_JAR names one that is already built, such as a release.
set -euo pipefail

usage() {
    sed -n '3s/^# //p' "$0"
    exit 2
}

suite=${1:-}
paper=${2:-26.3}
case $suite in integration | e2e | performance) ;; *) usage ;; esac

java=${JAVA:-java}
root=$(cd "$(dirname "$0")/.." && pwd)
server=$root/.servers/paper-$paper
bot=$root/tools/testbot
run=$root/run/$suite-$paper
port=${PORT:-25600}

checksum() {
    sha256sum "$1" | cut -d ' ' -f 1
}

# Downloads a file unless it is already here, and stops everything if it is not what was published.
fetch() {
    local url=$1 sum=$2 file=$3
    if [ -f "$file" ] && [ "$(checksum "$file")" = "$sum" ]; then
        return
    fi
    echo "Downloading ${url##*/}"
    curl --fail --silent --show-error --location --retry 5 --output "$file" "$url"
    if [ "$(checksum "$file")" != "$sum" ]; then
        echo "FAILED  ${url##*/} does not match its published checksum"
        rm "$file"
        exit 1
    fi
}

download_server() {
    local url sum
    mkdir -p "$server"
    read -r url sum < <(curl --fail --silent --show-error --retry 5 \
        "https://fill.papermc.io/v3/projects/paper/versions/$paper/builds/latest" \
        | jq -r '.downloads["server:default"] | "\(.url) \(.checksums.sha256)"')
    fetch "$url" "$sum" "$server/paper.jar"
    # Unpack it once here instead of once per server.
    (cd "$server" && "$java" -Dpaperclip.patchonly=true -jar paper.jar > /dev/null)
}

# The client library lags behind Minecraft. These two let it join a newer server.
download_client() {
    local via=https://hangarcdn.papermc.io/plugins/ViaVersion
    mkdir -p "$bot/plugins"
    fetch "$via/ViaVersion/versions/5.13.2/PAPER/ViaVersion-5.13.2.jar" \
        76868b1f77c0dfafe844120ff8048e26f899b21e3e8e1653111e4ffdff7cf67e "$bot/plugins/ViaVersion.jar"
    fetch "$via/ViaBackwards/versions/5.13.2/PAPER/ViaBackwards-5.13.2.jar" \
        160582b694ceb3353bcaec726bab11570c52b5349e5dec457f2ce8263c00dc85 "$bot/plugins/ViaBackwards.jar"
    (cd "$bot" && npm ci --no-audit --no-fund --silent)
}

# Older builds stay in the folder, and two versions of a plugin would clash.
newest() {
    ls -t "$root"/build/libs/"$1"-[0-9]*.jar | head -1
}

new_server() {
    local dir=$run/$1 port=$2 part
    mkdir -p "$dir/plugins/Movable"
    cp "$plugin" "$dir/plugins/Movable.jar"
    cp "$(newest MovableSelfTest)" "$dir/plugins/MovableSelfTest.jar"
    for part in cache libraries versions; do
        ln -s "$server/$part" "$dir/$part"
    done
    cat > "$dir/server.properties" <<PROPERTIES
level-type=minecraft\:flat
generate-structures=false
online-mode=false
server-ip=127.0.0.1
white-list=false
spawn-protection=0
server-port=$port
pause-when-empty-seconds=-1
view-distance=6
simulation-distance=6
PROPERTIES
    # Asking protection plugins needs a player. Waiting less makes the tests quicker.
    sed -e "s/probe: true/probe: $([ "$suite" = e2e ] && echo true || echo false)/" \
        -e 's/idle-seconds: 5/idle-seconds: 1/' -e 's/stow-after-seconds: 60/stow-after-seconds: 5/' \
        "$root/src/main/resources/config.yml" > "$dir/plugins/Movable/config.yml"
}

client() {
    timeout 580 node "$bot/bot.js" "$2" "$1" > "$run/$3-$1.log" 2>&1 &
}

# Runs a server until its test plugin stops it. The outcome is judged from the log.
serve() {
    local dir=$run/$1 log=$run/$2.log pid
    (cd "$dir" && exec timeout 600 "$java" -Xms1500m -Xmx1500m -Dcom.mojang.eula.agree=true \
        -Dmovable.selftest="$2" -Dmovable.selftest.only="${ONLY:-}" -jar "$server/paper.jar" nogui > "$log" 2>&1) &
    pid=$!
    while kill -0 $pid 2>/dev/null; do
        sleep 1
        if grep -q '\]: Done (' "$log" && ! grep -q SELFTEST "$log"; then
            echo "The server is up but the test plugin is not." >> "$log"
            kill $pid
        fi
    done
    wait $pid || true
}

failed=0
fail() {
    failed=1
    echo "FAILED  $1"
    if [ -n "${GITHUB_ACTIONS:-}" ]; then
        echo "::error title=$suite on Paper $paper::$1"
        echo "- :x: $1" >> "$GITHUB_STEP_SUMMARY"
    fi
}

# Anything but a clear pass is a failure.
judge() {
    local log=$run/$1.log bad
    grep -oE 'SELFTEST (ok|FAIL|info) .*|SELFTEST ==.*' "$log" | sed 's/^SELFTEST //' || true
    while read -r bad; do
        fail "$bad"
    done < <(grep -oE 'SELFTEST (FAIL|error) .*' "$log" | sed -E 's/^SELFTEST \w+ +//' || true)
    # An exception in the plugin is only logged by the server, so checks can pass around it.
    bad=$(grep -E 'ERROR\]: \[Movable\]|Could not pass event .* to Movable |Task #.* for Movable ' "$log" || true)
    if [ -n "$bad" ]; then
        grep -A15 -F "$(head -1 <<< "$bad")" "$log" | head -16
        fail "the plugin logged an error: $(head -1 <<< "$bad")"
    fi
    if ! grep -qE "SELFTEST (PASSED|FAILED) $1" "$log"; then
        tail -30 "$log"
        fail "$1 stopped before the end"
    elif [ -z "${ONLY:-}" ] && grep -q "SELFTEST PASSED $1" "$log" && ! grep -q 'SELFTEST ok' "$log"; then
        fail "$1 checked nothing"
    fi
}

cd "$root"
if [ -n "${MOVABLE_JAR:-}" ]; then
    plugin=$(realpath "$MOVABLE_JAR")
    ./gradlew --quiet selftestJar
else
    ./gradlew --quiet assemble
    plugin=$(newest Movable)
fi
echo "Testing $(basename "$plugin")"
download_server
rm -rf "$run"
mkdir -p "$run"

case $suite in
    integration)
        new_server world "$port"
        new_server crash-world $((port + 1))
        serve world integration &
        # The first server halts itself with crafts in the air. The second starts on what is left.
        serve crash-world crash
        serve crash-world recover
        wait
        judge integration
        judge crash
        judge recover
        ;;
    e2e)
        download_client
        for world in e2e multiplayer; do
            new_server $world $((port++))
            cp "$bot"/plugins/*.jar "$run/$world/plugins/"
            # Clients do not fall when nothing is under them, which looks like flying.
            echo allow-flight=true >> "$run/$world/server.properties"
        done
        client Tester $((port - 2)) e2e
        client Tester $((port - 1)) multiplayer
        client Guest $((port - 1)) multiplayer
        serve e2e e2e &
        serve multiplayer multiplayer
        wait $!
        judge e2e
        judge multiplayer
        ;;
    performance)
        new_server world "$port"
        serve world performance
        judge performance
        if [ -f "$run/world/performance.md" ]; then
            cat "$run/world/performance.md"
            if [ -n "${GITHUB_ACTIONS:-}" ]; then
                cat "$run/world/performance.md" >> "$GITHUB_STEP_SUMMARY"
            fi
        fi
        ;;
esac

echo
if [ $failed = 0 ]; then
    echo "PASSED  $suite on Paper $paper, $(cat "$run"/*.log | grep -c 'SELFTEST ok') checks"
else
    echo "FAILED  $suite on Paper $paper. Logs are in ${run#"$root"/}"
fi
exit $failed
