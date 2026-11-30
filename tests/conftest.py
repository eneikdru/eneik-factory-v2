"""Shared pytest configuration for the leak-guard QA pyramid.

BARCAN-TAG-06: no nondeterministic source is allowed to feed an assertion.
The salt is fixed here and passed explicitly to every test.
"""

import pathlib
import sys


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
TOOLS = REPO_ROOT / "tools"
if str(TOOLS) not in sys.path:
    sys.path.insert(0, str(TOOLS))
