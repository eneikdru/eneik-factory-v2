#!/usr/bin/env bash
# Local verification runner.
#
# Runs the mandatory verification stages for this repository. The entity leak
# guard is a mandatory stage: if it fails, the whole run aborts with a non-zero
# exit code so that a leak cannot reach a pull request regardless of operator
# diligence.
#
# Configuration:
#   ENEIK_LEAK_GUARD_ENABLED  (default: 1) set to 0 to disable the guard stage.
#                             Disabling it prints an explicit warning that
#                             anonymisation is unenforced.
#   ENEIK_VERIFY_LOG          (default: verify-run.log) path of the run log.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

LEAK_GUARD_ENABLED="${ENEIK_LEAK_GUARD_ENABLED:-1}"
VERIFY_LOG="${ENEIK_VERIFY_LOG:-verify-run.log}"

log() {
  printf '%s\n' "$*" | tee -a "$VERIFY_LOG"
}

: > "$VERIFY_LOG"
log "[verify] start $(date -u +%Y-%m-%dT%H:%M:%SZ)"

# --- Stage 1: entity leak guard (mandatory) --------------------------------
if [ "$LEAK_GUARD_ENABLED" = "1" ]; then
  log "[verify] stage: entity-leak-guard (mandatory)"
  REPORT_FILE="$(mktemp)"
  if ! python3 scripts/entity_leak_guard.py --root . --report "$REPORT_FILE"; then
    log "[verify] FAIL: entity-leak-guard detected a leak; aborting run"
    if [ -s "$REPORT_FILE" ]; then
      log "[verify] guard report:"
      cat "$REPORT_FILE" | tee -a "$VERIFY_LOG"
    fi
    rm -f "$REPORT_FILE"
    exit 1
  fi
  SCANNED="$(python3 - "$REPORT_FILE" <<'PY'
import json, sys
try:
    with open(sys.argv[1], "r", encoding="utf-8") as fh:
        data = json.load(fh)
except Exception:
    print("unknown")
    raise SystemExit(0)
print(data.get("scanned_artifacts", data.get("scanned", "unknown")))
PY
)"
  log "[verify] PASS: entity-leak-guard scanned_artifacts=$SCANNED"
  rm -f "$REPORT_FILE"
else
  log "[verify] WARNING: entity leak guard stage is DISABLED (ENEIK_LEAK_GUARD_ENABLED=0)."
  log "[verify] WARNING: anonymisation is UNENFORCED for this run."
fi

# --- Stage 2: backend tests -------------------------------------------------
log "[verify] stage: backend-tests"
if ! mvn -q clean test; then
  log "[verify] FAIL: backend-tests"
  exit 1
fi
log "[verify] PASS: backend-tests"

log "[verify] done $(date -u +%Y-%m-%dT%H:%M:%SZ)"
