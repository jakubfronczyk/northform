#!/usr/bin/env bash
# Every Gradle module has a tracked README.md (what it owns, what it may import, where new code goes), so a new agent
# or developer can place code without reading the rest of the repo. Fails when an included module has none.
set -euo pipefail
cd "$(dirname "$0")/.."

status=0
for m in $(grep -oE '":[A-Za-z0-9]+"' settings.gradle.kts | tr -d '":'); do
    if [ ! -f "$m/README.md" ]; then
        echo "check-modules: $m has no README.md (owns / may import / where new code goes)" >&2
        status=1
    fi
done
if [ $status -eq 0 ]; then echo "check-modules: ok"; fi
exit $status
