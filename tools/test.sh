#!/usr/bin/env bash
# The fast Wi-Fi engine end to end on Linux (needs root and /dev/net/tun): a real TUN device, the tablet's engine on it, the phone's relay
# on loopback. No Android needed. Run from anywhere: bash tools/test.sh
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/tj/fastwifi
javac -nowarn -d "$out" $src/Ip4.java $src/FastProto.java $src/KnownServers.java $src/TunStack.java $src/FastRelayCore.java \
  $src/WakeTail.java $src/ErrorBudget.java tools/test/FastE2E.java
java -cp "$out" com.tj.fastwifi.FastE2E
