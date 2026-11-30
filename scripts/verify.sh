#!/usr/bin/env bash
# Local verification runner.
#
# Runs the anonymisation leak guard as a MANDATORY stage. A guard failure
# aborts the run with a non-zero exit code. If the guard is disabled via
# ENEIK_LEAK_GUARD_ENABLED=false, the runner warns explicitly that
# anonymisation is UNENFORCED instead of silently skipping the check.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LOG_DIR="build"
mkdir -p "$LOG_DIR"
GUARD_LOG="$LOG_DIR/leak-guard.log"

if [ "${ENEIK_LEAK_GUARD_ENABLED:-true}" = "false" ]; then
  echo "WARNING: anonymisation leak guard is DISABLED (ENEIK_LEAK_GUARD_ENABLED=false)." >&2
  echo "WARNING: anonymisation is UNENFORCED for this run." >&2
else
  echo "[verify] stage: anonymisation leak guard"
  python3 scripts/entity_leak_guard.py --root . --log "$GUARD_LOG"
  echo "[verify] leak guard passed; scanned artifact count recorded in $GUARD_LOG"
fi

echo "[verify] stage: build and test"
mvn -B -ntp verify

echo "[verify] all stages passed"
