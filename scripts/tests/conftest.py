"""Shared fixtures for the entity leak guard test suite.

All fixtures are deterministic: the salt and the seeded blocked token are
fixed constants so that every digest comparison in the suite is reproducible
across runs and machines (Engineering Invariants: no unseeded nondeterminism
in a path a test asserts against).
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

import pytest

# Fixed salt used by every test. Never a real secret: this is a fixture value.
TEST_SALT = "eneik-test-salt-0001"

# A synthetic token that stands in for a real entity name. It is deliberately
# not a real name from the ontology so that the fixture itself cannot leak.
SEEDED_TOKEN = "ZzFixtureTokenAlpha"

# A second synthetic token used to prove that a clean branch stays clean.
CLEAN_TOKEN = "ZzFixtureTokenBeta"


def salted_digest(token: str, salt: str = TEST_SALT) -> str:
    """Return the lowercase hex SHA-256 of ``salt + token``.

    This mirrors the documented guard contract: the digest is computed over
    the salt concatenated with the token, never over the token alone, so that
    a stolen hash file cannot be reversed with a public rainbow table.
    """
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


@pytest.fixture()
def salt() -> str:
    return TEST_SALT


@pytest.fixture()
def seeded_token() -> str:
    return SEEDED_TOKEN


@pytest.fixture()
def clean_token() -> str:
    return CLEAN_TOKEN


@pytest.fixture()
def blocked_hashes_file(tmp_path: Path) -> Path:
    """Write a blocked-hashes JSON file containing exactly one seeded digest."""
    payload = {
        "salt": TEST_SALT,
        "blocked": [salted_digest(SEEDED_TOKEN)],
    }
    target = tmp_path / "blocked_hashes.json"
    target.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    return target


@pytest.fixture()
def leaky_repo(tmp_path: Path) -> Path:
    """Create a repository tree that contains the seeded blocked token."""
    repo = tmp_path / "leaky-repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "clean.py").write_text("VALUE = 1\n", encoding="utf-8")
    (repo / "src" / "leaky.py").write_text(
        "# operator note\nENTITY = \"%s\"\n" % SEEDED_TOKEN,
        encoding="utf-8",
    )
    return repo


@pytest.fixture()
def clean_repo(tmp_path: Path) -> Path:
    """Create a repository tree that contains no blocked token."""
    repo = tmp_path / "clean-repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "clean.py").write_text(
        "ENTITY = \"%s\"\n" % CLEAN_TOKEN, encoding="utf-8"
    )
    return repo
