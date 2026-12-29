#!/bin/bash
# Runs the self-test plugin on a throwaway server. See docs/TESTING.md.
# Usage: tools/selftest.sh <paper.jar> <land|water|air|crash|recover|player|bench> [port]
set -euo pipefail

jar=$(realpath "$1")
mode=$2
port=${3:-25600}
root=$(cd "$(dirname "$0")/.." && pwd)
dir=$root/run/$mode
if [ "$mode" = recover ]; then
    dir=$root/run/crash
else
    rm -rf "$dir"
fi
mkdir -p "$dir/plugins/Movable"
cp "$root"/build/libs/Movable*.jar "$dir/plugins/"
# Reuse what Paper unpacked next to its jar, if it was ever started there, instead of downloading it again.
for part in cache libraries versions; do
    if [ -d "$(dirname "$jar")/$part" ]; then
        ln -sfn "$(dirname "$jar")/$part" "$dir/$part"
    fi
done

if [ "$mode" != recover ]; then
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
    probe=false
    [ "$mode" = player ] && probe=true
    sed -e "s/probe: true/probe: $probe/" -e 's/idle-seconds: 5/idle-seconds: 1/' \
        -e 's/stow-after-seconds: 60/stow-after-seconds: 5/' \
        "$root/src/main/resources/config.yml" > "$dir/plugins/Movable/config.yml"
fi
if [ "$mode" = player ]; then
    cp "$root"/tools/testbot/plugins/*.jar "$dir/plugins/"
    (sleep 10; timeout 150 node "$root/tools/testbot/bot.js" "$port" > "$dir/bot.txt" 2>&1) &
fi

cd "$dir"
timeout 300 "${JAVA:-java}" -Xms1500m -Xmx1500m -Dcom.mojang.eula.agree=true -Dmovable.selftest="$mode" \
    -jar "$jar" nogui > log.txt 2>&1 || true
grep SELFTEST log.txt || true
grep -q 'SELFTEST PASSED' log.txt
