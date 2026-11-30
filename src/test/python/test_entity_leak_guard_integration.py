"""Integration tests: registry + audit gate decision.

BARCAN-TAG-06 / ACP-108: the guard must be reachable from its own defect. These
tests drive the real gate entry point with a seeded blocked token and assert the
outcome the audit layer would record, not a mocked boolean.
"""

import importlib.util
import json
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    return _load_guard()


@pytest.fixture()
def salt():
    return "integration-salt"


def _write_blocked_hashes(path: Path, digests):
    path.write_text(json.dumps(sorted(digests)), encoding="utf-8")


def test_seeded_blocked_token_blocks_the_branch(guard, tmp_path, salt):
    """Given a fixture branch with a seeded blocked token, the gate blocks."""
    blocked_token = "ENT-013"
    hashes = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(hashes, {guard.salted_digest(blocked_token, salt)})

    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "src.txt").write_text(f"const x = '{blocked_token}';\n", encoding="utf-8")

    result = guard.evaluate_gate(
        paths=[branch / "src.txt"],
        blocked_hashes_path=hashes,
        salt=salt,
    )
    assert result.outcome == "BLOCKED"
    assert result.exit_code == 1
    assert result.findings, "a blocked outcome must carry at least one finding"
    assert blocked_token not in guard.render_report(result.findings)


def test_clean_branch_is_allowed(guard, tmp_path, salt):
    """Given a clean branch, the gate allows the PR."""
    hashes = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(hashes, {guard.salted_digest("ENT-013", salt)})

    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "src.txt").write_text("const x = 'ENT-001';\n", encoding="utf-8")

    result = guard.evaluate_gate(
        paths=[branch / "src.txt"],
        blocked_hashes_path=hashes,
        salt=salt,
    )
    assert result.outcome == "ALLOWED"
    assert result.exit_code == 0
    assert result.findings == []


def test_gate_fails_closed_on_missing_hash_file(guard, tmp_path, salt):
    """A missing hash file must not silently allow the branch."""
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "src.txt").write_text("anything\n", encoding="utf-8")

    result = guard.evaluate_gate(
        paths=[branch / "src.txt"],
        blocked_hashes_path=tmp_path / "missing.json",
        salt=salt,
    )
    assert result.outcome == "ERROR"
    assert result.exit_code == 2


def test_registry_entities_are_all_coded(guard):
    """The shipped registry must contain only ENT-xxx codes, no real names."""
    registry = REPO_ROOT / "src" / "main" / "resources" / "ontology" / "entity-registry.json"
    if not registry.is_file():
        pytest.skip(f"registry fixture not present at {registry}")
    data = json.loads(registry.read_text(encoding="utf-8"))
    entities = data.get("entities", data if isinstance(data, list) else [])
    assert entities, "registry must not be empty"
    for entity in entities:
        code = entity.get("code") or entity.get("id")
        assert code and code.startswith("ENT-"), f"uncoded entity: {entity!r}"
