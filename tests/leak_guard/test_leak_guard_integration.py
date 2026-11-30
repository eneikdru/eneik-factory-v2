"""Integration tests: registry + audit gate produce blocked/allowed PR outcomes.

A fixture branch with a seeded blocked token must produce a blocked outcome;
a clean branch must produce an allowed outcome. The blocked value must never
appear in the rendered outcome (zero-leak guarantee).

Run with:  python -m pytest tests/leak_guard -q
"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


SALT = "integration-fixed-salt"
BLOCKED_TOKEN = "ENT-042"


def _write_branch(root: Path, files: dict[str, str]) -> Path:
    for rel, content in files.items():
        target = root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
    return root


def test_seeded_blocked_token_blocks_pr(guard, tmp_path):
    blocked = {guard.salted_digest(BLOCKED_TOKEN, SALT)}
    branch = _write_branch(
        tmp_path / "branch",
        {
            "src/main/java/Example.java": "class Example {}\n",
            "docs/notes.md": f"see {BLOCKED_TOKEN} for details\n",
        },
    )
    findings = guard.scan_paths([branch], SALT, blocked)
    outcome = guard.evaluate_gate(findings)
    assert outcome.blocked is True
    assert outcome.exit_code == 1
    assert BLOCKED_TOKEN not in outcome.message
    assert "docs/notes.md" in outcome.message


def test_clean_branch_allows_pr(guard, tmp_path):
    blocked = {guard.salted_digest(BLOCKED_TOKEN, SALT)}
    branch = _write_branch(
        tmp_path / "branch",
        {
            "src/main/java/Example.java": "class Example {}\n",
            "docs/notes.md": "no identifiers here\n",
        },
    )
    findings = guard.scan_paths([branch], SALT, blocked)
    outcome = guard.evaluate_gate(findings)
    assert outcome.blocked is False
    assert outcome.exit_code == 0


def test_blocked_hashes_fixture_round_trip(guard, tmp_path):
    fixture = tmp_path / "blocked_hashes.json"
    digest = guard.salted_digest(BLOCKED_TOKEN, SALT)
    fixture.write_text('{"salt": "%s", "hashes": ["%s"]}' % (SALT, digest), encoding="utf-8")
    loaded_salt, loaded_hashes = guard.load_blocked_hashes(fixture)
    assert loaded_salt == SALT
    assert digest in loaded_hashes


def test_malformed_fixture_maps_to_exit_two(guard, tmp_path):
    fixture = tmp_path / "blocked_hashes.json"
    fixture.write_text('{"salt": "%s", "hashes": ["zzz"]}' % SALT, encoding="utf-8")
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(fixture)
    assert guard.EXIT_MALFORMED == 2
