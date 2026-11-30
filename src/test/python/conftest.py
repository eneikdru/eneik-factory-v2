"""Pytest configuration for the Python-side verification suite.

Keeps the repository root importable for tests that need to locate
``scripts/`` and ``docs/`` without relying on the invocation directory.
"""

from __future__ import annotations

import os
import sys

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)

if REPO_ROOT not in sys.path:
    sys.path.insert(0, REPO_ROOT)
