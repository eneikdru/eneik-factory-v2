"""Shared pytest configuration for the leak-guard test package.

Keeps the suite hermetic: no network, no wall-clock dependence, deterministic
ordering. Generated artifacts (caches, reports) are written under the pytest
tmp dir only and are excluded from version control by the nested .gitignore.
"""

from __future__ import annotations

import sys
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
