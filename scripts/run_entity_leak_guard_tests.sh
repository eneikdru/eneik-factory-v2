#!/usr/bin/env bash
# Verification entry point for the entity leak guard falsification suite.
#
# Exit code is the gate: 0 = suite passed, non-zero = suite failed.
# No artifacts are written; the suite runs entirely in temporary directories.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

exec python3 -m unittest discover \
  -s src/test/python \
  -p 'test_entity_leak_guard.py' \
  -v
