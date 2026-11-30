#!/usr/bin/env bash
# Local verification runner for the blind SHA-256 entity leak guard.
#
# Operator journey: run this before committing. On a leak it aborts with a
# non-zero exit code and prints the offending file and line plus a hash
# prefix - never the blocked value itself.
#
# Exit codes: 0 = clean, 1 = leak (ABORT), 2 = configuration error.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GUARD="${SCRIPT_DIR}/entity_leak_guard.py"

if [ ! -f "${GUARD}" ]; then
  echo "run_leak_guard: guard script not found: ${GUARD}" >&2
  exit 2
fi

PYTHON_BIN="${PYTHON_BIN:-python3}"

"${PYTHON_BIN}" "${GUARD}" "$@"
status=$?

case "${status}" in
  0)
    echo "run_leak_guard: CLEAN - safe to commit"
    exit 0
    ;;
  1)
    echo "run_leak_guard: ABORT - leak detected, commit blocked" >&2
    exit 1
    ;;
  *)
    echo "run_leak_guard: configuration error (exit ${status})" >&2
    exit 2
    ;;
esac
