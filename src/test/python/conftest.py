"""Shared pytest configuration for the leak-guard QA pyramid.

BARCAN-TAG-06: no test in this package may depend on wall-clock time, RNG, or
a generated id. This conftest only makes the repository root importable so the
fixtures can locate scripts/entity_leak_guard.py deterministically.
"""

import pathlib
import sys


REPO_ROOT = pathlib.Path(__file__).resolve().parents[3]

if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
