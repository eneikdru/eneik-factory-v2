#!/usr/bin/env bash
# Local verification runner for the anonymisation / leak-guard gate.
#
# Runs the blind SHA-256 entity leak guard over the working tree and aborts
# BEFORE any commit is made when a leak is detected. The offending file and
# line are reported; the blocked value itself is never printed.
#
# Exit codes:
#   0  clean
#   1  leak detected (commit must be aborted)
#   2  configuration / usage error
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

BLOCKED_LIST="${BLOCKED_LIST:-${REPO_ROOT}/scripts/blocked_entities.sha256}"
SALT="${ENTITY_LEAK_SALT:-eneik-entity-leak-guard-v1}"
PYTHON_BIN="${PYTHON_BIN:-python3}"

if [[ ! -f "${BLOCKED_LIST}" ]]; then
  echo "verify-local: blocked list not found: ${BLOCKED_LIST}" >&2
  exit 2
fi

if ! command -v "${PYTHON_BIN}" >/dev/null 2>&1; then
  echo "verify-local: python interpreter not found: ${PYTHON_BIN}" >&2
  exit 2
fi

echo "verify-local: running entity leak guard over ${REPO_ROOT}" >&2

set +e
"${PYTHON_BIN}" "${SCRIPT_DIR}/entity_leak_guard.py" \
  --root "${REPO_ROOT}" \
  --blocked "${BLOCKED_LIST}" \
  --salt "${SALT}"
status=$?
set -e

case "${status}" in
  0)
    echo "verify-local: OK - no blocked entities found" >&2
    exit 0
    ;;
  1)
    echo "verify-local: ABORT - blocked entity detected; commit must not proceed" >&2
    exit 1
    ;;
  *)
    echo "verify-local: ERROR - leak guard failed with status ${status}" >&2
    exit 2
    ;;
esac
