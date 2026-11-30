#!/usr/bin/env bash
# Local verification runner for the anonymisation leak-guard gate.
#
# Runs the leak guard against the working tree BEFORE any commit. If a leak is
# found the run aborts with a non-zero exit code and prints the offending
# file:line (never the blocked value).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
REGISTRY="${LEAK_REGISTRY:-${REPO_ROOT}/scripts/entity_registry.txt}"

if [[ ! -f "${REGISTRY}" ]]; then
  echo "verify-local: registry not found: ${REGISTRY}" >&2
  exit 2
fi

echo "verify-local: running leak guard against ${REPO_ROOT}"
if ! python3 "${SCRIPT_DIR}/entity_leak_guard.py" \
    --registry "${REGISTRY}" \
    "${REPO_ROOT}/src" "${REPO_ROOT}/scripts" "${REPO_ROOT}/docs"; then
  status=$?
  if [[ ${status} -eq 1 ]]; then
    echo "verify-local: ABORT - entity leak detected; commit blocked." >&2
  else
    echo "verify-local: ABORT - leak guard configuration error (${status})." >&2
  fi
  exit "${status}"
fi

echo "verify-local: leak guard clean"
