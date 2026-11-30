"""Shared fixtures for the blind entity leak guard test pyramid.

Every fixture is deterministic: the salt is a fixed constant, temporary
directories are created per-test by pytest, and blocked digests are derived
from the same fixed salt so a run is reproducible byte-for-byte.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPTS_DIR = REPO_ROOT / "scripts"

# Make ``entity_leak_guard`` importable without installing the project.
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

# Fixed salt: the guard is salted, and the tests must never depend on a
# secret from the environment. This value is test-only and carries no
# production meaning.
TEST_SALT = "qa-test-salt-5447f7f2"

# A token that is deliberately NOT a real entity name. It exists only so the
# falsification test has something concrete to inject and catch.
INJECTED_TOKEN = "qa-injected-token-5447f7f2"


def salted_digest(value: str, salt: str = TEST_SALT) -> str:
    """Return the salted SHA-256 hex digest the guard is expected to match."""

    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


@pytest.fixture()
def salt() -> str:
    return TEST_SALT


@pytest.fixture()
def injected_token() -> str:
    return INJECTED_TOKEN


@pytest.fixture()
def injected_digest(injected_token: str) -> str:
    return salted_digest(injected_token)


def write_registry(path: Path, digests: list[str]) -> Path:
    """Write a blocked-hash registry JSON document and return its path."""

    path.write_text(
        json.dumps({"blocked_hashes": digests}, indent=2),
        encoding="utf-8",
    )
    return path


@pytest.fixture()
def registry_file(tmp_path: Path, injected_digest: str) -> Path:
    """A registry seeded with exactly one blocked digest."""

    return write_registry(tmp_path / "blocked_hashes.json", [injected_digest])


@pytest.fixture()
def clean_registry_file(tmp_path: Path) -> Path:
    """A registry with no blocked digests at all."""

    return write_registry(tmp_path / "blocked_hashes.json", [])


@pytest.fixture()
def guard_script() -> Path:
    """Absolute path to the guard entry point under test."""

    script = SCRIPTS_DIR / "entity_leak_guard.py"
    assert script.is_file(), "guard script missing: %s" % script
    return script


@pytest.fixture()
def subprocess_env() -> dict:
    """A minimal, deterministic environment for subprocess runs."""

    env = {
        "PATH": os.environ.get("PATH", ""),
        "PYTHONPATH": str(SCRIPTS_DIR),
        "PYTHONHASHSEED": "0",
        "LC_ALL": "C.UTF-8",
        "LANG": "C.UTF-8",
    }
    return env
