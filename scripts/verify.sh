#!/usr/bin/env bash
# Local verification runner. Runs the mandatory anonymisation leak guard as a
# blocking stage, then the build. Any stage failure aborts with non-zero exit.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

log() { printf '[verify] %s\n' "$*" >&2; }

log "stage 1/2: entity leak guard (mandatory)"
if ! python3 scripts/entity_leak_guard.py --root "$ROOT_DIR"; then
  log "FAILED: entity leak guard detected a blocked token; aborting"
  exit 1
fi
log "stage 1/2: leak guard passed"

log "stage 2/2: build"
if ! mvn -q -B -DskipTests=false verify; then
  log "FAILED: build"
  exit 1
fi
log "stage 2/2: build passed"

log "all stages passed"
