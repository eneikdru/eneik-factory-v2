#!/usr/bin/env bash
# Local verification runner.
#
# Mandatory stages, executed in order. Any stage that exits non-zero aborts
# the whole run with a non-zero exit code. The entity leak guard is a
# mandatory stage: a leak must not be able to reach a pull request
# regardless of operator diligence.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LOG_DIR="${ROOT_DIR}/build"
mkdir -p "$LOG_DIR"
GUARD_LOG="${LOG_DIR}/entity-leak-guard.log"

# Configuration switch. Default: guard is enforced.
# Set ENEIK_LEAK_GUARD=off to temporarily disable the guard during an
# investigation. Disabling is loud on purpose: it must never be silent.
LEAK_GUARD_MODE="${ENEIK_LEAK_GUARD:-on}"

run_leak_guard() {
  if [ "$LEAK_GUARD_MODE" = "off" ]; then
    echo "WARNING: entity leak guard is DISABLED via ENEIK_LEAK_GUARD=off." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run; do not open a PR from it." >&2
    return 0
  fi

  echo "==> Stage: entity leak guard (blocking)"
  python3 scripts/entity_leak_guard.py \
    --blocked-hashes docs/factory-2.0/blocked_hashes.json \
    --scan . \
    --log "$GUARD_LOG"
  echo "==> entity leak guard passed; scanned-artifact count recorded in $GUARD_LOG"
}

run_build() {
  echo "==> Stage: build and test"
  mvn -B verify
}

main() {
  run_leak_guard
  run_build
  echo "==> Verification complete"
}

main "$@"
