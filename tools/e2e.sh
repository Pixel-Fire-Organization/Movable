#!/bin/bash
# Builds the plugin and runs every end-to-end test on real servers, side by side. The same tests run on
# GitHub for each push. See docs/TESTING.md.
# Usage: tools/e2e.sh [paper version] [test ...]
set -euo pipefail

version=${1:-26.3}
shift || true
tests=("$@")
if [ ${#tests[@]} -eq 0 ]; then
    tests=(land water air crash player)
fi
cd "$(dirname "$0")/.."
./gradlew --quiet assemble
jar=$(tools/e2e-setup.sh "$version" | tail -1)

declare -A running
port=25600
mkdir -p run
for test in "${tests[@]}"; do
    port=$((port + 1))
    tools/selftest.sh "$jar" "$test" "$port" > "run/$test.txt" 2>&1 &
    running[$test]=$!
done
failed=0
for test in "${tests[@]}"; do
    if wait "${running[$test]}"; then
        echo "PASSED $test ($(grep -c 'SELFTEST ok' "run/$test.txt") checks)"
    else
        failed=1
        echo "FAILED $test"
        grep -E 'SELFTEST (FAIL|error)' "run/$test.txt" || tail -20 "run/$test.txt"
    fi
done
exit $failed
