#!/usr/bin/env bash
# All tests that need no Android (Java 17 or newer). Run from anywhere: bash tools/test.sh
# 1. the relay rests: FastQuietTest, with Android's own way of waiting on sockets put into Java (tools/test/androidpoll)
# 2. the engine end to end on a real Linux TUN device, the same way of waiting: FastE2E (needs root and /dev/net/tun, skipped without)
set -euo pipefail
cd "$(dirname "$0")/.."
export LC_ALL=C.UTF-8
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/tj/fastwifi
engine="$src/Ip4.java $src/FastProto.java $src/KnownServers.java $src/TunStack.java $src/FastRelayCore.java $src/WakeTail.java \
  $src/ErrorBudget.java"
[ -f $src/SelectorRest.java ] && engine="$engine $src/SelectorRest.java"
. tools/lib-androidpoll.sh
android_poll "$out/androidpoll" || { echo "Android's way of waiting could not be compiled (Java 17 or newer is needed)"; exit 1; }
javac -proc:none -nowarn -encoding UTF-8 -d "$out/c" $engine tools/test/*.java

echo "== the relay rests while nothing moves"
timeout 300 java $ANDROID_POLL -cp "$out/c" com.tj.fastwifi.FastQuietTest

echo "== the engine end to end"
if [ "$(id -u)" != 0 ] || [ ! -c /dev/net/tun ]; then
  echo "SKIPPED: needs root and /dev/net/tun"
else
  timeout 600 java $ANDROID_POLL -cp "$out/c" com.tj.fastwifi.FastE2E
fi
echo "all tests passed"
