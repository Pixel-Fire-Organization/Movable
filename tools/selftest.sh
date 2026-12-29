#!/bin/bash
# Runs one end-to-end test on a throwaway server in run/<test>. See docs/TESTING.md.
# Usage: tools/selftest.sh <paper.jar> <land|water|air|crash|player|bench> [port]
set -euo pipefail

jar=$(realpath "$1")
test=$2
port=${3:-25600}
root=$(cd "$(dirname "$0")/.." && pwd)
dir=$root/run/$test

serve() {
    local log=$1 mode=$2
    (cd "$dir" && timeout 300 "${JAVA:-java}" -Xms1500m -Xmx1500m -Dcom.mojang.eula.agree=true \
        -Dmovable.selftest="$mode" -jar "$jar" nogui > "$log" 2>&1) || true
    if ! grep SELFTEST "$dir/$log"; then
        echo "The server never got as far as testing:"
        tail -40 "$dir/$log"
        return 1
    fi
    grep -q 'SELFTEST PASSED' "$dir/$log"
}

rm -rf "$dir"
mkdir -p "$dir/plugins/Movable"
for name in Movable MovableSelfTest; do
    # Only the newest build: two versions of a plugin would clash.
    cp "$(ls -t "$root"/build/libs/$name-[0-9]*.jar | head -1)" "$dir/plugins/$name.jar"
done
# Reuse what Paper unpacked next to its jar, if it was ever started there, instead of downloading it again.
for part in cache libraries versions; do
    if [ -d "$(dirname "$jar")/$part" ]; then
        ln -sfn "$(dirname "$jar")/$part" "$dir/$part"
    fi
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
probe=false
if [ "$test" = player ]; then
    probe=true
    cp "$root"/tools/testbot/plugins/*.jar "$dir/plugins/"
    timeout 200 node "$root/tools/testbot/bot.js" "$port" > "$dir/bot.txt" 2>&1 &
fi
sed -e "s/probe: true/probe: $probe/" -e 's/idle-seconds: 5/idle-seconds: 1/' \
    -e 's/stow-after-seconds: 60/stow-after-seconds: 5/' \
    "$root/src/main/resources/config.yml" > "$dir/plugins/Movable/config.yml"

serve log.txt "$test"
if [ "$test" = crash ]; then
    # The server halted itself with crafts in the air. Start it again on the same world.
    serve log-recover.txt recover
fi
