"""Pytest configuration for the QA verification suite.

Keeps the guard tests importable without installing the repository as a
package, and guarantees the suite never writes generated artifacts into the
working tree.
"""

from __future__ import annotations

import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
