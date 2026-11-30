"""Shared fixtures for the leak-guard QA pyramid.

Every fixture is deterministic: no clock, no randomness, no network. The
blocked token used across tests is a fixed literal so a failure is always
reproducible (BARCAN-TAG-06: no flaky tests).
"""

from __future__ import annotations

import json
import os
import sys

import pytest

_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A fixed, obviously-fake token used as the "blocked name" in tests. It is
# never a real entity name; it exists only to be hashed.
BLOCKED_TOKEN = "ZzBlockedFixtureTokenQq"
CLEAN_TOKEN = "ZzCleanFixtureTokenQq"


@pytest.fixture
def blocked_token() -> str:
    return BLOCKED_TOKEN


@pytest.fixture
def clean_token() -> str:
    return CLEAN_TOKEN


@pytest.fixture
def blocked_digest() -> str:
    return guard.sha256_hex(BLOCKED_TOKEN)


def write_registry(path: str, digests) -> str:
    """Write a registry JSON file containing ``digests`` and return its path."""

    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


@pytest.fixture
def registry_file(tmp_path, blocked_digest) -> str:
    """A registry seeded with exactly one blocked digest."""

    return write_registry(
        str(tmp_path / "blocked_hashes.json"), [blocked_digest]
    )


@pytest.fixture
def empty_registry_file(tmp_path) -> str:
    """A registry with no blocked digests (clean baseline)."""

    return write_registry(str(tmp_path / "blocked_hashes.json"), [])
