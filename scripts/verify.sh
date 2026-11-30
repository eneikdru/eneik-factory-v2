#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory verification stages for this repository. The entity leak
# guard is a mandatory stage: if it fails, the runner aborts with a non-zero
# exit code and no further stage runs. The guard result (including the count of
# scanned artifacts) is recorded in the run log.
#
# The guard may be temporarily disabled for local debugging only via
# ENEIK_LEAK_GUARD_DISABLED=1. When disabled the runner prints an explicit
# warning that anonymisation is unenforced; it never silently skips the stage.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG_DIR="${ROOT_DIR}/build"
LOG_FILE="${LOG_DIR}/verify.log"
GUARD_LOG="${LOG_DIR}/entity-leak-guard.log"
BLOCKED_HASHES="${ROOT_DIR}/docs/factory-2.0/blocked_hashes.json"

mkdir -p "${LOG_DIR}"
: > "${LOG_FILE}"

log() {
  printf '%s\n' "$*" | tee -a "${LOG_FILE}"
}

run_leak_guard() {
  if [ "${ENEIK_LEAK_GUARD_DISABLED:-0}" = "1" ]; then
    log "WARNING: entity leak guard is DISABLED (ENEIK_LEAK_GUARD_DISABLED=1)."
    log "WARNING: anonymisation is UNENFORCED for this run; do not open a PR from this state."
    return 0
  fi

  log "[stage] entity leak guard"
  if ! python3 "${ROOT_DIR}/scripts/entity_leak_guard.py" \
      --root "${ROOT_DIR}" \
      --blocked "${BLOCKED_HASHES}" \
      --log "${GUARD_LOG}" 2>&1 | tee -a "${LOG_FILE}"; then
    log "[stage] entity leak guard FAILED - aborting verification"
    return 1
  fi

  local scanned
  scanned="$(grep -oE 'scanned[_ ]artifacts[=: ]+[0-9]+' "${GUARD_LOG}" 2>/dev/null | grep -oE '[0-9]+' | tail -n 1 || true)"
  if [ -n "${scanned}" ]; then
    log "[stage] entity leak guard PASSED (scanned artifacts: ${scanned})"
  else
    log "[stage] entity leak guard PASSED"
  fi
}

run_build() {
  log "[stage] maven verify"
  if ! mvn -B -ntp verify 2>&1 | tee -a "${LOG_FILE}"; then
    log "[stage] maven verify FAILED"
    return 1
  fi
  log "[stage] maven verify PASSED"
}

main() {
  log "verification started: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  run_leak_guard
  run_build
  log "verification PASSED"
}

main "$@"
