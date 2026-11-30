#!/usr/bin/env bash
# Local verification runner. This is the single entrypoint used by both
# developers locally and by CI, so a guard wired here is reachable from the
# defect it is meant to catch (a blocked token committed on the branch).
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_SCRIPT="${LEAK_GUARD_SCRIPT:-scripts/entity_leak_guard.py}"
LEAK_GUARD_ENABLED="${LEAK_GUARD_ENABLED:-true}"
LEAK_GUARD_LOG="${LEAK_GUARD_LOG:-build/verification/leak-guard.log}"

log() { printf '[verify] %s\n' "$*" >&2; }

run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" != "true" ]; then
    log "WARNING: anonymisation leak guard is DISABLED (LEAK_GUARD_ENABLED=$LEAK_GUARD_ENABLED)."
    log "WARNING: anonymisation is UNENFORCED for this run; a blocked token could reach a pull request."
    return 0
  fi

  if [ ! -f "$LEAK_GUARD_SCRIPT" ]; then
    log "ERROR: leak guard script not found at $LEAK_GUARD_SCRIPT; anonymisation cannot be enforced."
    return 1
  fi

  mkdir -p "$(dirname "$LEAK_GUARD_LOG")"
  log "Running anonymisation leak guard: $LEAK_GUARD_SCRIPT"

  local guard_output guard_status
  set +e
  guard_output="$(python3 "$LEAK_GUARD_SCRIPT" 2>&1)"
  guard_status=$?
  set -e

  printf '%s\n' "$guard_output" | tee "$LEAK_GUARD_LOG" >&2

  local scanned
  scanned="$(printf '%s\n' "$guard_output" | sed -n 's/.*scanned[_ ]artifacts[=: ]\+\([0-9][0-9]*\).*/\1/p' | tail -n 1)"
  if [ -z "$scanned" ]; then
    scanned="unknown"
  fi

  if [ "$guard_status" -ne 0 ]; then
    log "LEAK GUARD FAILED (exit $guard_status); scanned artifacts: $scanned. Aborting verification."
    return "$guard_status"
  fi

  log "Leak guard passed; scanned artifacts: $scanned"
  return 0
}

main() {
  log "Stage 1/2: anonymisation leak guard (mandatory)"
  run_leak_guard

  log "Stage 2/2: build and tests"
  if [ -x "./mvnw" ]; then
    ./mvnw -B verify
  else
    mvn -B verify
  fi

  log "Verification completed successfully."
}

main "$@"
