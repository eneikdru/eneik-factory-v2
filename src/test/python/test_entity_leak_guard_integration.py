"""Integration tests for the registry + audit wiring of entity_leak_guard.

Role: BARCAN-TAG-06 (QA Automation).
Verifies that a fixture branch with a seeded blocked token produces a blocked
outcome and a clean branch produces an allowed outcome, using the real guard
entry point against real files on disk.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    return _load_guard_module()


def _salted_digest(salt: str, token: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, digests) -> None:
    path.write_text(json.dumps({"hashes": list(digests)}), encoding="utf-8")


def test_seeded_blocked_token_blocks_branch(guard, tmp_path):
    salt = "integration-salt"
    token = "ENT-007"
    digest = _salted_digest(salt, token)

    blocked_file = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked_file, [digest])

    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "src.txt").write_text(f"leaked {token}\n", encoding="utf-8")

    digests = guard.load_blocked_digests(blocked_file)
    findings = guard.scan_paths([branch], salt=salt, blocked_digests=digests)

    assert findings, "seeded blocked token must produce a blocked outcome"
    assert guard.exit_code_for(findings) == 1


def test_clean_branch_is_allowed(guard, tmp_path):
    salt = "integration-salt"
    digest = _salted_digest(salt, "ENT-007")

    blocked_file = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked_file, [digest])

    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "src.txt").write_text("ENT-001 is a coded reference\n", encoding="utf-8")

    digests = guard.load_blocked_digests(blocked_file)
    findings = guard.scan_paths([branch], salt=salt, blocked_digests=digests)

    assert findings == [], "clean branch must produce an allowed outcome"
    assert guard.exit_code_for(findings) == 0
