#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory stages in order. The entity leak guard is a BLOCKING
# stage: if it fails, the runner aborts with a non-zero exit code and no
# further stage executes. If the guard is disabled via configuration, the
# runner emits an explicit warning that anonymisation is UNENFORCED.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_ENABLED="${LEAK_GUARD_ENABLED:-true}"
LEAK_GUARD_LOG="${LEAK_GUARD_LOG:-leak-guard.log}"
BLOCKED_HASHES="${BLOCKED_HASHES:-docs/factory-2.0/blocked_hashes.json}"

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" != "true" ]; then
    echo "WARNING: entity leak guard is DISABLED - anonymisation is UNENFORCED for this run." >&2
    return 0
  fi

  echo "[verify] stage: entity leak guard (blocking)"
  if ! python3 scripts/entity_leak_guard.py \
      --root . \
      --blocked "$BLOCKED_HASHES" \
      --log "$LEAK_GUARD_LOG"; then
    echo "[verify] FAILED: entity leak guard detected a leak; aborting." >&2
    exit 1
  fi
  echo "[verify] entity leak guard passed; result recorded in $LEAK_GUARD_LOG"
}

run_build() {
  echo "[verify] stage: build and test"
  mvn -B -ntp verify
}

run_leak_guard
run_build

echo "[verify] all stages passed"
