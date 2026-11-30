"""Shared pytest configuration for the leak-guard QA pyramid.

BARCAN-TAG-06: no nondeterministic source is allowed to feed an assertion. The
salt used by tests is fixed here so every run is reproducible.
"""

import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))


@pytest.fixture(scope="session")
def fixed_salt():
    return "qa-fixed-salt"
