#!/usr/bin/env bash
# Local verification runner for the Factory 2.0 build pipeline.
#
# Stages (in order, fail-fast):
#   1. entity leak guard  (MANDATORY unless explicitly disabled in config)
#   2. maven build + tests
#
# Exit codes:
#   0  all stages passed
#   1  a stage failed
#   2  configuration error
#
# Configuration (environment variables):
#   ENEIK_LEAK_GUARD_ENABLED   "true" (default) | "false"
#   ENEIK_LEAK_GUARD_SCAN_DIR  directory scanned by the guard (default: repo root)
#   ENEIK_LEAK_GUARD_SCRIPT    path to the guard script (default: scripts/entity_leak_guard.py)
#   ENEIK_SKIP_BUILD           "true" to run only the guard stage

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

LEAK_GUARD_ENABLED="${ENEIK_LEAK_GUARD_ENABLED:-true}"
LEAK_GUARD_SCAN_DIR="${ENEIK_LEAK_GUARD_SCAN_DIR:-$REPO_ROOT}"
LEAK_GUARD_SCRIPT="${ENEIK_LEAK_GUARD_SCRIPT:-$REPO_ROOT/scripts/entity_leak_guard.py}"
SKIP_BUILD="${ENEIK_SKIP_BUILD:-false}"

log() {
  printf '[verify] %s\n' "$*"
}

fail() {
  printf '[verify] FAIL: %s\n' "$*" >&2
  exit 1
}

# ---------------------------------------------------------------------------
# Stage 1: entity leak guard
# ---------------------------------------------------------------------------
run_leak_guard() {
  if [ "$LEAK_GUARD_ENABLED" != "true" ]; then
    printf '[verify] WARNING: entity leak guard is DISABLED via ENEIK_LEAK_GUARD_ENABLED=false.\n' >&2
    printf '[verify] WARNING: anonymisation is UNENFORCED for this run.\n' >&2
    return 0
  fi

  if [ ! -f "$LEAK_GUARD_SCRIPT" ]; then
    fail "entity leak guard script not found at $LEAK_GUARD_SCRIPT"
  fi

  if ! command -v python3 >/dev/null 2>&1; then
    fail "python3 is required to run the entity leak guard"
  fi

  log "stage 1/2: entity leak guard (scan dir: $LEAK_GUARD_SCAN_DIR)"

  local guard_log
  guard_log="$(mktemp)"
  local guard_status=0
  python3 "$LEAK_GUARD_SCRIPT" --scan-dir "$LEAK_GUARD_SCAN_DIR" >"$guard_log" 2>&1 || guard_status=$?

  local scanned
  scanned="$(grep -Eo 'scanned[_ ]artifacts[=: ]+[0-9]+' "$guard_log" | grep -Eo '[0-9]+' | tail -n 1 || true)"
  if [ -z "$scanned" ]; then
    scanned="$(grep -Eo 'scanned[=: ]+[0-9]+' "$guard_log" | grep -Eo '[0-9]+' | tail -n 1 || true)"
  fi
  if [ -z "$scanned" ]; then
    scanned="unknown"
  fi

  if [ "$guard_status" -ne 0 ]; then
    cat "$guard_log" >&2
    rm -f "$guard_log"
    fail "entity leak guard detected a leak (scanned artifacts: $scanned)"
  fi

  cat "$guard_log"
  rm -f "$guard_log"
  log "stage 1/2: entity leak guard PASSED (scanned artifacts: $scanned)"
}

# ---------------------------------------------------------------------------
# Stage 2: build + tests
# ---------------------------------------------------------------------------
run_build() {
  if [ "$SKIP_BUILD" = "true" ]; then
    log "stage 2/2: build skipped via ENEIK_SKIP_BUILD=true"
    return 0
  fi

  if [ ! -f "$REPO_ROOT/pom.xml" ]; then
    fail "pom.xml not found at $REPO_ROOT/pom.xml"
  fi

  log "stage 2/2: maven build + tests"
  if ! ( cd "$REPO_ROOT" && mvn -B -q verify ); then
    fail "maven build failed"
  fi
  log "stage 2/2: maven build PASSED"
}

run_leak_guard
run_build

log "all verification stages passed"
