#!/usr/bin/env bash
# Every Gradle module has a tracked README.md (what it owns, what it may import, where new code goes), so a new agent
# or developer can place code without reading the rest of the repo. Fails when a module has none.
# The module list is tools/module-edges.txt: `./gradlew checkModuleEdges` keeps it equal to the real modules.
set -euo pipefail
cd "$(dirname "$0")/.."

status=0
for m in $(grep -vE '^\s*(#|$)' tools/module-edges.txt | awk '{print $1}'); do
    if [ ! -f "$m/README.md" ]; then
        echo "check-modules: $m has no README.md (owns / may import / where new code goes)" >&2
        status=1
    fi
done
if [ $status -eq 0 ]; then echo "check-modules: ok"; fi
exit $status
