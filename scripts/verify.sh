#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory stages for this repository in order. The entity leak
# guard is a mandatory stage: if it fails, the run aborts with a non-zero
# exit code and no later stage executes.
#
# Configuration:
#   ENEIK_LEAK_GUARD_ENABLED=0   temporarily disable the guard stage.
#                                The runner then prints an explicit warning
#                                that anonymisation is UNENFORCED.
#
# Exit codes:
#   0  all stages passed
#   1  a stage failed
#   2  usage/configuration error

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

LEAK_GUARD_ENABLED="${ENEIK_LEAK_GUARD_ENABLED:-1}"
LEAK_GUARD_SCRIPT="scripts/entity_leak_guard.py"
LEAK_GUARD_REGISTRY="docs/factory-2.0/blocked_hashes.json"
RUN_LOG_DIR="target/verification"
RUN_LOG="$RUN_LOG_DIR/verify.log"

mkdir -p "$RUN_LOG_DIR"
: > "$RUN_LOG"

log() {
  printf '%s\n' "$*" | tee -a "$RUN_LOG"
}

fail() {
  log "FAIL: $*"
  exit 1
}

log "== local verification run =="
log "repo: $REPO_ROOT"

# ---------------------------------------------------------------------------
# Stage 1: entity leak guard (mandatory)
# ---------------------------------------------------------------------------
if [ "$LEAK_GUARD_ENABLED" = "0" ]; then
  log "WARNING: entity leak guard stage is DISABLED by configuration"
  log "WARNING: anonymisation is UNENFORCED for this run"
else
  log "-- stage: entity leak guard --"
  if [ ! -f "$LEAK_GUARD_SCRIPT" ]; then
    fail "leak guard script not found: $LEAK_GUARD_SCRIPT"
  fi
  if [ ! -f "$LEAK_GUARD_REGISTRY" ]; then
    fail "leak guard registry not found: $LEAK_GUARD_REGISTRY"
  fi

  GUARD_JSON="$RUN_LOG_DIR/leak-guard.json"
  if ! python3 "$LEAK_GUARD_SCRIPT" \
      --root . \
      --registry "$LEAK_GUARD_REGISTRY" \
      --json > "$GUARD_JSON" 2>> "$RUN_LOG"; then
    cat "$GUARD_JSON" >> "$RUN_LOG" 2>/dev/null || true
    fail "entity leak guard detected a leak; aborting verification"
  fi

  SCANNED="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["files_scanned"])' "$GUARD_JSON")"
  COMPARED="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["hashes_compared"])' "$GUARD_JSON")"
  log "leak guard: CLEAN"
  log "leak guard: scanned $SCANNED artifacts, compared $COMPARED hashes"
fi

# ---------------------------------------------------------------------------
# Stage 2: backend tests
# ---------------------------------------------------------------------------
log "-- stage: backend tests --"
if ! mvn -q clean test 2>&1 | tee -a "$RUN_LOG"; then
  fail "backend tests failed"
fi
log "backend tests: PASS"

log "== verification complete: PASS =="
