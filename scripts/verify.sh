#!/usr/bin/env bash
#
# Local verification runner.
#
# Runs the mandatory stages for this repository in order. The entity leak
# guard is a blocking stage: if it fails, the runner aborts immediately with a
# non-zero exit code and no further stage is executed.
#
# Configuration:
#   ENEIK_LEAK_GUARD_ENABLED  - set to "false" to skip the guard stage.
#                               Skipping is allowed for local debugging only and
#                               prints an explicit unenforced-anonymisation warning.
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_ENABLED="${ENEIK_LEAK_GUARD_ENABLED:-true}"
BLOCKED_HASHES="docs/factory-2.0/blocked_hashes.json"
GUARD_SCRIPT="scripts/entity_leak_guard.py"

log() {
  printf '[verify] %s\n' "$*"
}

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" = "false" ]; then
    log "WARNING: entity leak guard stage is DISABLED via ENEIK_LEAK_GUARD_ENABLED=false."
    log "WARNING: anonymisation is UNENFORCED for this run; do not open a pull request from this result."
    return 0
  fi

  if [ ! -f "$GUARD_SCRIPT" ]; then
    log "ERROR: leak guard script not found at $GUARD_SCRIPT"
    exit 2
  fi

  log "stage: entity leak guard (blocking)"
  local output
  if ! output="$(python3 "$GUARD_SCRIPT" --root . --blocked "$BLOCKED_HASHES" 2>&1)"; then
    printf '%s\n' "$output"
    log "ERROR: entity leak guard FAILED - aborting verification (anonymisation gate)."
    exit 1
  fi
  printf '%s\n' "$output"

  local scanned
  scanned="$(printf '%s\n' "$output" | sed -n 's/.*scanned[^0-9]*\([0-9][0-9]*\).*/\1/p' | tail -n 1)"
  if [ -z "$scanned" ]; then
    scanned="unknown"
  fi
  log "entity leak guard PASSED - scanned artifacts: $scanned"
}

run_build() {
  log "stage: maven build and test"
  mvn -B verify
  log "maven build and test PASSED"
}

main() {
  log "starting local verification"
  run_leak_guard
  run_build
  log "all verification stages PASSED"
}

main "$@"
