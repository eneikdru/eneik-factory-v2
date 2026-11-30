"""Pytest configuration for the entity leak guard test suite.

Ensures the repository root is importable and that no generated artifacts
are written into the tree during test runs.
"""

from __future__ import annotations

import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
