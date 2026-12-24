#!/usr/bin/env bash
# One command: everything the phone has about Northform, in one timestamped folder.
#   Logs/app.log      every log line of a debug build (app, run, location, polar)
#   Recordings/       each run, as the replay fixture
#   Crashes/          the phone's crash reports (newest first), filtered to Northform
# Usage: tools/pull-device-logs.sh [device name or UDID]   (default: the first paired iPhone)
set -euo pipefail
cd "$(dirname "$0")/.."
BUNDLE=com.jakubfronczyk.northform
DEVICE="${1:-$(xcrun devicectl list devices 2>/dev/null | awk '/available \(paired\)/ && /iPhone/ {for(i=1;i<=NF;i++) if ($i ~ /^[0-9A-F]{8}-[0-9A-F]{16}$/) {print $i; exit}}')}"
[ -n "$DEVICE" ] || { echo "no paired iPhone found (unlock it, plug it in)"; exit 1; }
OUT="build/device-logs/$(date +%Y-%m-%d_%H-%M-%S)"
mkdir -p "$OUT"
pull() { xcrun devicectl device copy from --device "$DEVICE" --domain-type "$1" ${2:+--domain-identifier "$2"} --source "$3" --destination "$4" >/dev/null 2>&1 || echo "  (nothing at $3)"; }
pull appDataContainer "$BUNDLE" Documents/Logs "$OUT/Logs"
pull appDataContainer "$BUNDLE" Documents/Recordings "$OUT/Recordings"
mkdir -p "$OUT/all-crashes"; pull systemCrashLogs "" / "$OUT/all-crashes"
mkdir -p "$OUT/Crashes"; find "$OUT/all-crashes" -iname '*northform*' -exec cp {} "$OUT/Crashes/" \; 2>/dev/null || true
rm -rf "$OUT/all-crashes"
ln -sfn "$(basename "$OUT")" build/device-logs/latest
echo "pulled to $OUT (also build/device-logs/latest)"
echo "  log lines: $(cat "$OUT"/Logs/*.log 2>/dev/null | wc -l | tr -d ' ')  runs: $(ls "$OUT"/Recordings 2>/dev/null | wc -l | tr -d ' ')  crashes: $(ls "$OUT"/Crashes 2>/dev/null | wc -l | tr -d ' ')"
