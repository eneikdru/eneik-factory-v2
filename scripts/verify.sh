#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory entity leak guard stage first, then the build.
# The leak guard is a blocking stage: a non-zero exit aborts the whole run.
#
# Configuration:
#   ENTITY_LEAK_GUARD_ENABLED=true|false  (default: true)
#
# When the guard is disabled, the runner prints an explicit warning that
# anonymisation is UNENFORCED and continues with the build.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG_DIR="${ROOT_DIR}/build"
LOG_FILE="${LOG_DIR}/entity-leak-guard.log"
GUARD_ENABLED="${ENTITY_LEAK_GUARD_ENABLED:-true}"

mkdir -p "${LOG_DIR}"

run_leak_guard() {
  if [ "${GUARD_ENABLED}" = "false" ]; then
    echo "WARNING: entity leak guard is DISABLED (ENTITY_LEAK_GUARD_ENABLED=false)." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run." >&2
    {
      echo "entity-leak-guard: SKIPPED (disabled by configuration)"
      echo "anonymisation: UNENFORCED"
    } > "${LOG_FILE}"
    return 0
  fi

  echo "==> Running entity leak guard (blocking stage)"
  if ! python3 "${ROOT_DIR}/scripts/entity_leak_guard.py" --root "${ROOT_DIR}" --log "${LOG_FILE}"; then
    echo "ERROR: entity leak guard failed; aborting verification." >&2
    exit 1
  fi
  echo "==> Entity leak guard passed"
}

run_build() {
  echo "==> Running build and tests"
  ( cd "${ROOT_DIR}" && mvn -B -ntp verify )
}

run_leak_guard
run_build

echo "==> Verification complete"
