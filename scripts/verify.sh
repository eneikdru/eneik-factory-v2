#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory stages for this repository in order. The entity leak
# guard is a blocking stage: if it fails, the runner aborts with a non-zero
# exit code and no further stage executes.
#
# Configuration is read from scripts/verify.config (simple KEY=VALUE file).
# Setting LEAK_GUARD_ENABLED=false disables the guard stage, but the runner
# then prints an explicit warning that anonymisation is unenforced.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
CONFIG_FILE="${SCRIPT_DIR}/verify.config"

LEAK_GUARD_ENABLED="true"
LEAK_GUARD_BLOCKED_HASHES="docs/factory-2.0/blocked_hashes.json"
LEAK_GUARD_SCAN_ROOT="."
LEAK_GUARD_REPORT="leak-guard-report.json"

if [[ -f "${CONFIG_FILE}" ]]; then
  # shellcheck disable=SC1090
  source "${CONFIG_FILE}"
fi

cd "${REPO_ROOT}"

run_leak_guard() {
  if [[ "${LEAK_GUARD_ENABLED}" != "true" ]]; then
    echo "WARNING: entity leak guard is DISABLED in ${CONFIG_FILE}." >&2
    echo "WARNING: anonymisation is UNENFORCED for this run." >&2
    return 0
  fi

  echo "[verify] stage: entity leak guard (blocking)"
  if ! python3 scripts/entity_leak_guard.py \
      --blocked-hashes "${LEAK_GUARD_BLOCKED_HASHES}" \
      --scan-root "${LEAK_GUARD_SCAN_ROOT}" \
      --report "${LEAK_GUARD_REPORT}"; then
    echo "[verify] FAILED: entity leak guard detected a leak; aborting." >&2
    exit 1
  fi
  echo "[verify] stage: entity leak guard passed"
}

run_build() {
  echo "[verify] stage: maven verify"
  mvn -B --no-transfer-progress verify
  echo "[verify] stage: maven verify passed"
}

run_leak_guard
run_build

echo "[verify] all stages passed"
