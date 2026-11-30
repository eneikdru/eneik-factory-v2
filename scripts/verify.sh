#!/usr/bin/env bash
# Local verification runner for the Eneik Factory build.
#
# Stages (in order):
#   1. entity-leak-guard  (mandatory unless LEAK_GUARD_ENABLED=false)
#   2. maven-test         (unit + integration tests)
#
# Exit code is non-zero if any mandatory stage fails.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

LEAK_GUARD_ENABLED="${LEAK_GUARD_ENABLED:-true}"
LEAK_GUARD_SCRIPT="${LEAK_GUARD_SCRIPT:-scripts/entity_leak_guard.py}"
LEAK_GUARD_SCAN_ROOT="${LEAK_GUARD_SCAN_ROOT:-.}"

log() { printf '[verify] %s\n' "$*"; }

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" != "true" ]; then
    log "WARNING: entity-leak-guard stage is DISABLED via LEAK_GUARD_ENABLED=$LEAK_GUARD_ENABLED"
    log "WARNING: anonymisation is UNENFORCED for this run; do not merge on this result alone."
    return 0
  fi

  if [ ! -f "$LEAK_GUARD_SCRIPT" ]; then
    log "ERROR: leak guard script not found at $LEAK_GUARD_SCRIPT"
    return 2
  fi

  log "stage: entity-leak-guard (scan root: $LEAK_GUARD_SCAN_ROOT)"
  local output
  if ! output="$(python3 "$LEAK_GUARD_SCRIPT" --scan-root "$LEAK_GUARD_SCAN_ROOT" 2>&1)"; then
    printf '%s\n' "$output"
    log "ERROR: entity-leak-guard FAILED - aborting verification"
    return 1
  fi
  printf '%s\n' "$output"
  local scanned
  scanned="$(printf '%s\n' "$output" | sed -n 's/.*scanned[ =:]\{1,\}\([0-9][0-9]*\).*/\1/p' | tail -n1)"
  if [ -z "$scanned" ]; then scanned="unknown"; fi
  log "entity-leak-guard PASSED (scanned artifacts: $scanned)"
  return 0
}

run_maven_tests() {
  log "stage: maven-test"
  if ! mvn -B -q test; then
    log "ERROR: maven-test FAILED"
    return 1
  fi
  log "maven-test PASSED"
  return 0
}

main() {
  local rc=0
  run_leak_guard || rc=$?
  if [ "$rc" -ne 0 ]; then
    log "verification aborted: entity-leak-guard stage failed (exit $rc)"
    exit "$rc"
  fi
  run_maven_tests || rc=$?
  if [ "$rc" -ne 0 ]; then
    log "verification aborted: maven-test stage failed (exit $rc)"
    exit "$rc"
  fi
  log "verification PASSED"
  exit 0
}

main "$@"
