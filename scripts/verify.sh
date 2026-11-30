#!/usr/bin/env bash
# Local verification runner for the Eneik Factory build.
#
# The entity leak guard is a MANDATORY stage: if it fails, this script aborts
# with a non-zero exit code and no further stage runs. The guard result
# (including the count of scanned artifacts) is recorded in the run log.
#
# If the guard is disabled via ENTITY_LEAK_GUARD_ENABLED=false, the runner
# emits an explicit warning that anonymisation is UNENFORCED and continues.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

RUN_LOG="${VERIFY_RUN_LOG:-verify-run.log}"
GUARD_LOG="${ENTITY_LEAK_GUARD_LOG:-entity-leak-guard.log}"
GUARD_ENABLED="${ENTITY_LEAK_GUARD_ENABLED:-true}"
BLOCKED_HASHES="${ENTITY_LEAK_GUARD_BLOCKED_HASHES:-docs/factory-2.0/blocked_hashes.json}"
SCAN_ROOT="${ENTITY_LEAK_GUARD_SCAN_ROOT:-.}"

log() {
  printf '%s\n' "$*" | tee -a "$RUN_LOG"
}

: > "$RUN_LOG"
log "=== verify.sh run started ==="

if [ "$GUARD_ENABLED" = "false" ]; then
  log "WARNING: entity leak guard is DISABLED via ENTITY_LEAK_GUARD_ENABLED=false."
  log "WARNING: anonymisation is UNENFORCED for this run; a leak could reach a pull request."
else
  log "--- stage: entity-leak-guard (mandatory) ---"
  if ! python3 scripts/entity_leak_guard.py \
        --scan-root "$SCAN_ROOT" \
        --blocked-hashes "$BLOCKED_HASHES" \
        --log-file "$GUARD_LOG"; then
    log "FAIL: entity leak guard detected a blocked token; aborting verification."
    exit 1
  fi
  SCANNED_COUNT="$(grep -Eo 'scanned[_ ]artifacts[=: ]+[0-9]+' "$GUARD_LOG" | tail -n1 | grep -Eo '[0-9]+' || true)"
  if [ -z "${SCANNED_COUNT:-}" ]; then
    SCANNED_COUNT="unknown"
  fi
  log "PASS: entity leak guard clean; scanned artifacts: ${SCANNED_COUNT}"
fi

log "--- stage: maven-verify ---"
if ! mvn -B -q verify; then
  log "FAIL: maven verify failed."
  exit 1
fi
log "PASS: maven verify"

log "=== verify.sh run finished successfully ==="
