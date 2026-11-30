"""Shared pytest configuration for the leak-guard test suite.

BARCAN-TAG-06: no generated artifacts are written into the repository; all
fixtures live under pytest's tmp_path.
"""

from __future__ import annotations

import sys
from pathlib import Path


SCRIPTS_DIR = Path(__file__).resolve().parents[1]
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))
