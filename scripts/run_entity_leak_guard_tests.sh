#!/usr/bin/env bash
# Verification entry point for the blind entity leak guard falsification suite.
# Role: BARCAN-TAG-06. Exit code is the gate: 0 = suite passed, non-zero = failed.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

python3 -m unittest discover \
  -s src/test/python \
  -p 'test_entity_leak_guard.py' \
  -v
