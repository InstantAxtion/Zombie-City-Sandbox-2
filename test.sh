#!/usr/bin/env bash
# Runs the game's tests on a desktop JVM. The game has no Android code in it, so nothing is stubbed.
#   ./test.sh            every test
#   ./test.sh save       only the tests whose names start with "save"
#   ./test.sh none       compile only (for OsmImport and the other desktop tools)
#   ./test.sh --shots    also play through every screen with taps and save screenshots to build/shots
#   ./test.sh --balance [attempts] [campaigns] [difficulty] [levels] [stages]   the bots play every stage: the balance table
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/test
mkdir -p build/test
javac -nowarn -encoding UTF-8 -d build/test $(find src/core desktop/src -name "*.java") 2>&1 | grep -v "^Picked up" || true
[ -f build/test/com/instantaxtion/zcs2/v2/Tests.class ] || { echo "compile failed"; exit 1; }
run() { java -Djava.awt.headless=true -Xmx3g -cp build/test "$@" 2>&1 | grep --line-buffered -v '^Picked up'; }
if [ "${1:-}" = "--shots" ]; then
    run com.instantaxtion.zcs2.v2.Tests
    run com.instantaxtion.zcs2.v2.Shots build/shots
    exit 0
fi
if [ "${1:-}" = "--balance" ]; then
    shift
    run com.instantaxtion.zcs2.v2.Balance "$@"
    exit 0
fi
run com.instantaxtion.zcs2.v2.Tests "$@"
exit "${PIPESTATUS[0]}"
