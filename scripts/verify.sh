#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory stages in order and aborts with a non-zero exit code as
# soon as any stage fails. The entity leak guard is a mandatory stage: a leak
# found here aborts the run before any build or test work is attempted, so a
# blocked token cannot reach a pull request regardless of operator diligence.
#
# Configuration:
#   ENEIK_LEAK_GUARD_DISABLED=1  - skip the guard stage (development only).
#                                  Emits an explicit warning that anonymisation
#                                  is unenforced for this run.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

GUARD_SCRIPT="scripts/entity_leak_guard.py"
BLOCKED_HASHES="docs/factory-2.0/blocked_hashes.json"

run_leak_guard() {
  if [ "${ENEIK_LEAK_GUARD_DISABLED:-0}" = "1" ]; then
    echo "WARNING: entity leak guard is DISABLED via ENEIK_LEAK_GUARD_DISABLED=1." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run; results are not audit-grade." >&2
    return 0
  fi

  echo "[verify] stage: entity leak guard (blocking)"
  if [ ! -f "$GUARD_SCRIPT" ]; then
    echo "[verify] ERROR: leak guard script not found at $GUARD_SCRIPT" >&2
    return 1
  fi

  local guard_args=(--root .)
  if [ -f "$BLOCKED_HASHES" ]; then
    guard_args+=(--blocked "$BLOCKED_HASHES")
  fi

  python3 "$GUARD_SCRIPT" "${guard_args[@]}"
  local status=$?
  if [ "$status" -ne 0 ]; then
    echo "[verify] FAILED: entity leak guard detected blocked tokens (exit $status)." >&2
    return "$status"
  fi
  echo "[verify] stage: entity leak guard passed"
}

run_build() {
  echo "[verify] stage: maven verify"
  mvn -B -ntp verify
}

main() {
  run_leak_guard
  run_build
  echo "[verify] all stages passed"
}

main "$@"
