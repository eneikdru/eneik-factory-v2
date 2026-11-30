"""Pytest bootstrap for the entity leak guard test package.

Keeps the repository root importable so the guard module can be loaded by
path, and pins the salt used by fixtures to a fixed value so no test depends
on the ambient environment.
"""

from __future__ import annotations

import sys
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]

if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))


FIXED_TEST_SALT = "fixed-test-salt"
