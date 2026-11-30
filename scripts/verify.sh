#!/usr/bin/env bash
# Local verification runner for the anonymisation leak-guard gate.
#
# Scans the working tree for blocked entity tokens using salted digests from
# the registry. On a leak it aborts BEFORE any commit and prints the offending
# file and line number, never the blocked value itself.
#
# Exit codes: 0 clean, 1 leak found, 2 usage/registry error.
set -euo pipefail

ROOT="${1:-.}"
REGISTRY="${ENEIK_LEAK_REGISTRY:-$ROOT/.leak-registry}"
SALT="${ENEIK_LEAK_SALT:-eneik-local-salt}"

if [ ! -d "$ROOT" ]; then
  echo "verify: root not found: $ROOT" >&2
  exit 2
fi

if [ ! -f "$REGISTRY" ]; then
  echo "verify: registry not found: $REGISTRY" >&2
  exit 2
fi

# Delegate to the Java guard so the runner and the tests share one code path.
if ! command -v mvn >/dev/null 2>&1; then
  echo "verify: mvn not available" >&2
  exit 2
fi

mvn -q -o -DskipTests=false -Dtest=EntityLeakGuardRunnerTest \
  -Deneik.leak.root="$ROOT" \
  -Deneik.leak.registry="$REGISTRY" \
  -Deneik.leak.salt="$SALT" \
  test
status=$?

if [ "$status" -eq 0 ]; then
  echo "verify: clean"
  exit 0
fi

echo "verify: leak detected - aborting before commit" >&2
exit 1
