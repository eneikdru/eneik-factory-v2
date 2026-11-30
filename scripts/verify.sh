#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory entity leak guard stage first, then the build.
# The leak guard is a blocking stage: any non-zero exit aborts the run.
# If the guard is disabled via LEAK_GUARD_ENABLED=false, the runner emits an
# explicit warning that anonymisation is UNENFORCED and continues.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_ENABLED="${LEAK_GUARD_ENABLED:-true}"
LEAK_GUARD_LOG="${LEAK_GUARD_LOG:-leak-guard.log}"
BLOCKED_HASHES="${BLOCKED_HASHES:-docs/factory-2.0/blocked_hashes.json}"

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" = "false" ]; then
    echo "WARNING: entity leak guard is DISABLED via LEAK_GUARD_ENABLED=false." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run." >&2
    return 0
  fi

  echo "[verify] stage: entity-leak-guard (blocking)"
  if ! python3 scripts/entity_leak_guard.py \
      --root . \
      --blocked-hashes "$BLOCKED_HASHES" \
      --log "$LEAK_GUARD_LOG"; then
    echo "[verify] entity-leak-guard FAILED - aborting verification." >&2
    exit 1
  fi
  echo "[verify] entity-leak-guard passed."
}

run_build() {
  echo "[verify] stage: build"
  mvn -B -ntp verify
}

run_leak_guard
run_build

echo "[verify] all stages passed."
