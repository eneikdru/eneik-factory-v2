#!/usr/bin/env bash
# Local verification runner.
# The entity leak guard is a MANDATORY stage: if it fails, the whole run aborts
# with a non-zero exit code so a leak cannot reach a pull request.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

GUARD_ENABLED="${ENTITY_LEAK_GUARD_ENABLED:-true}"
REPORT_FILE="${ENTITY_LEAK_GUARD_REPORT:-leak-guard-report.json}"

if [ "$GUARD_ENABLED" = "true" ]; then
  echo "[verify] stage: entity_leak_guard (mandatory)"
  python3 scripts/entity_leak_guard.py \
    --root . \
    --blocked docs/factory-2.0/blocked_hashes.json \
    --report "$REPORT_FILE"
  GUARD_EXIT=$?
  if [ "$GUARD_EXIT" -ne 0 ]; then
    echo "[verify] entity_leak_guard FAILED (exit $GUARD_EXIT) - aborting verification" >&2
    exit "$GUARD_EXIT"
  fi
  if [ -f "$REPORT_FILE" ]; then
    SCANNED=$(python3 -c "import json;print(json.load(open('$REPORT_FILE')).get('scanned',0))")
    echo "[verify] entity_leak_guard: scanned_artifacts=$SCANNED"
  else
    echo "[verify] entity_leak_guard: scanned_artifacts=unknown (no report)"
  fi
else
  echo "[verify] WARNING: entity_leak_guard is DISABLED by configuration (ENTITY_LEAK_GUARD_ENABLED=$GUARD_ENABLED)." >&2
  echo "[verify] WARNING: anonymisation is UNENFORCED for this run." >&2
fi

echo "[verify] stage: maven_verify"
mvn -B -ntp verify

echo "[verify] all stages passed"
