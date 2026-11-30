#!/usr/bin/env bash
# Local verification runner: aborts before commit when a blocked entity token
# is present. Reports only file and line, never the blocked value.
set -euo pipefail

ROOT="${1:-.}"
BLOCKLIST="${ENTITY_BLOCKLIST:-${ROOT}/scripts/entity_blocklist.txt}"
SALT="${ENTITY_SALT:-eneik-anonymisation-v1}"

if [[ ! -f "${BLOCKLIST}" ]]; then
  echo "verify: blocklist not found: ${BLOCKLIST}" >&2
  exit 2
fi

set +e
python3 "${ROOT}/scripts/entity_leak_guard.py" \
  --root "${ROOT}" \
  --blocklist "${BLOCKLIST}" \
  --salt "${SALT}"
status=$?
set -e

case "${status}" in
  0)
    echo "verify: clean, no blocked entity tokens"
    ;;
  1)
    echo "verify: ABORTED before commit - blocked entity token detected (see file:line above)" >&2
    exit 1
    ;;
  3)
    echo "verify: ABORTED - malformed blocklist" >&2
    exit 3
    ;;
  *)
    echo "verify: ABORTED - guard configuration error" >&2
    exit 2
    ;;
esac
