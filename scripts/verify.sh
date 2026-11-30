#!/usr/bin/env bash
#
# Local verification runner.
#
# Runs the mandatory entity leak guard stage first, then the Maven build.
# The leak guard is a blocking stage: a non-zero exit aborts the whole run
# with a non-zero exit code, so a leak cannot reach a pull request regardless
# of operator diligence.
#
# Configuration:
#   ENEIK_LEAK_GUARD_ENABLED  (default: 1)  set to 0 to temporarily disable the
#                                           guard stage. Disabling it prints an
#                                           explicit warning that anonymisation
#                                           is unenforced.
#   ENEIK_LEAK_GUARD_LOG      (default: leak-guard-verify.log)
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_ENABLED="${ENEIK_LEAK_GUARD_ENABLED:-1}"
LEAK_GUARD_LOG="${ENEIK_LEAK_GUARD_LOG:-leak-guard-verify.log}"
LEAK_GUARD_SCRIPT="scripts/entity_leak_guard.py"
BLOCKED_HASHES="docs/factory-2.0/blocked_hashes.json"

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" = "0" ]; then
    echo "WARNING: entity leak guard stage is DISABLED (ENEIK_LEAK_GUARD_ENABLED=0)." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run; a leak may reach a pull request." >&2
    return 0
  fi

  if [ ! -f "$LEAK_GUARD_SCRIPT" ]; then
    echo "ERROR: leak guard script not found at $LEAK_GUARD_SCRIPT" >&2
    return 1
  fi

  echo "==> Running mandatory entity leak guard stage"
  if ! python3 "$LEAK_GUARD_SCRIPT" --root . --blocked "$BLOCKED_HASHES" --log "$LEAK_GUARD_LOG"; then
    echo "ERROR: entity leak guard FAILED; aborting verification (anonymisation gate)." >&2
    return 1
  fi

  echo "==> Entity leak guard passed; audit recorded in $LEAK_GUARD_LOG"
  return 0
}

run_leak_guard

if [ "$LEAK_GUARD_ENABLED" = "0" ]; then
  echo "WARNING: proceeding to build with anonymisation UNENFORCED." >&2
fi

echo "==> Running Maven build and tests"
mvn -B --no-transfer-progress verify

echo "==> Verification complete"
