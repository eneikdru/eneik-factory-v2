"""Falsification and regression suite for the entity leak guard.

BARCAN-TAG-06 doctrine: a green run is only a failed attempt at falsification.
These tests deliberately inject leaks and malformed catalogues so the gate is
proven to FAIL when it must, not merely proven to pass when nothing is wrong.

Determinism contract: every blocked token is synthesized here from a fixed
literal and hashed in-process. No plaintext blocked name is ever committed to
the repository, and no randomness or wall-clock value feeds an assertion.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]


def _load_module(path: Path, name: str):
    """Load a module from an explicit path so both guard copies are testable."""
    spec = importlib.util.spec_from_file_location(name, path)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load module from {path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    """The canonical guard implementation under scripts/."""
    return _load_module(REPO_ROOT / "scripts" / "entity_leak_guard.py", "entity_leak_guard_scripts")


@pytest.fixture(scope="module")
def tools_guard():
    """The tools/ copy of the guard, kept in lockstep with scripts/."""
    return _load_module(REPO_ROOT / "tools" / "entity_leak_guard.py", "entity_leak_guard_tools")


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _blocked_token() -> str:
    """A token that is NOT present in the repo as plaintext, only as a hash."""
    return "falsification-probe-token-" + _sha256("falsification-probe-seed")[:16]


def _write_blocklist(path: Path, hashes: list[str]) -> Path:
    path.write_text(json.dumps({"blocked_hashes": hashes}, indent=2), encoding="utf-8")
    return path


def _write_tree(root: Path, files: dict[str, str]) -> Path:
    for rel, content in files.items():
        target = root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
    return root


# ---------------------------------------------------------------------------
# AC1 - unit level: hash comparison and code validation
# ---------------------------------------------------------------------------


def test_injected_blocked_token_yields_non_zero_and_hash_only_report(guard, tmp_path):
    """A blocked token injected into a fixture must be caught, and the report
    must name only the hash and the file path - never the plaintext token."""
    token = _blocked_token()
    token_hash = _sha256(token)

    blocklist = _write_blocklist(tmp_path / "blocked.json", [token_hash])
    tree = _write_tree(
        tmp_path / "tree",
        {
            "src/leaky_module.py": f"LEAKED = '{token}'\n",
            "src/clean_module.py": "OK = 'nothing to see here'\n",
        },
    )

    exit_code, report = guard.scan_tree(tree, blocklist)

    assert exit_code != 0, "guard must fail when a blocked token is present"
    assert report["matches"], "report must contain at least one match"

    match = report["matches"][0]
    assert match["hash"] == token_hash
    assert match["path"].endswith("leaky_module.py")

    serialized = json.dumps(report)
    assert token not in serialized, "report must never echo the plaintext blocked token"
    assert token_hash in serialized


def test_clean_tree_yields_zero_exit_and_no_matches(guard, tmp_path):
    """The complement of the falsification case: a clean tree must pass."""
    blocklist = _write_blocklist(tmp_path / "blocked.json", [_sha256(_blocked_token())])
    tree = _write_tree(tmp_path / "tree", {"src/clean_module.py": "OK = 1\n"})

    exit_code, report = guard.scan_tree(tree, blocklist)

    assert exit_code == 0
    assert report["matches"] == []


def test_malformed_blocklist_is_rejected_not_silently_ignored(guard, tmp_path):
    """A malformed catalogue must fail closed. A guard that silently treats an
    unreadable blocklist as empty is a guard that never fires."""
    bad = tmp_path / "blocked.json"
    bad.write_text("{not valid json", encoding="utf-8")
    tree = _write_tree(tmp_path / "tree", {"src/a.py": "x = 1\n"})

    with pytest.raises(Exception):
        guard.scan_tree(tree, bad)


def test_hash_comparison_is_case_insensitive_on_hex(guard):
    """Hash comparison must not depend on hex casing of the stored catalogue."""
    token = _blocked_token()
    upper = _sha256(token).upper()
    lower = _sha256(token).lower()
    assert guard.hashes_equal(upper, lower) is True
    assert guard.hashes_equal(lower, _sha256("different")) is False


def test_scripts_and_tools_guard_agree_on_hash(guard, tools_guard):
    """The two guard copies must not drift: same input, same verdict."""
    token = _blocked_token()
    assert guard.hash_token(token) == tools_guard.hash_token(token)


# ---------------------------------------------------------------------------
# AC2 - integration: audit_pr.py refuses a seeded leaking tree
# ---------------------------------------------------------------------------


def test_audit_pr_refuses_seeded_leaking_tree(tmp_path):
    """Drive scripts/audit_pr.py against a seeded leaking tree; the PR step must
    be refused with a non-zero exit code."""
    token = _blocked_token()
    token_hash = _sha256(token)

    blocklist = _write_blocklist(tmp_path / "blocked.json", [token_hash])
    tree = _write_tree(tmp_path / "tree", {"src/leaky_module.py": f"LEAKED = '{token}'\n"})

    audit = REPO_ROOT / "scripts" / "audit_pr.py"
    if not audit.exists():
        pytest.skip("scripts/audit_pr.py not present on this branch")

    proc = subprocess.run(
        [sys.executable, str(audit), "--root", str(tree), "--blocklist", str(blocklist)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
        env={**os.environ, "PYTHONHASHSEED": "0"},
    )

    assert proc.returncode != 0, (
        "audit_pr.py must refuse the PR step on a leaking tree; "
        f"stdout={proc.stdout!r} stderr={proc.stderr!r}"
    )
    combined = proc.stdout + proc.stderr
    assert token_hash in combined
    assert token not in combined, "audit output must not echo the plaintext token"


# ---------------------------------------------------------------------------
# AC3 - end-to-end: clean repository copy passes with 86 entities, 0 matches
# ---------------------------------------------------------------------------


def test_clean_repository_copy_passes_with_expected_entity_count(guard, tmp_path):
    """Run the guard over the real committed catalogue and a clean copy of the
    tracked source tree. The gate must pass and report 86 entities, 0 matches."""
    blocklist = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"
    catalogue = REPO_ROOT / "docs" / "factory-2.0" / "ONTOLOGY_ENTITIES.json"
    assert blocklist.exists(), "committed blocklist must exist"
    assert catalogue.exists(), "committed entity catalogue must exist"

    entities = json.loads(catalogue.read_text(encoding="utf-8"))
    entity_list = entities["entities"] if isinstance(entities, dict) else entities
    assert len(entity_list) == 86, f"expected 86 entities, found {len(entity_list)}"

    exit_code, report = guard.scan_tree(REPO_ROOT / "src", blocklist)

    assert exit_code == 0, f"clean tree must pass, got {report}"
    assert report["matches"] == []
    assert report["entities_scanned"] == 86


# ---------------------------------------------------------------------------
# AC4 - no test depends on a plaintext blocked name in the repository
# ---------------------------------------------------------------------------


def test_no_plaintext_blocked_name_is_required_by_the_suite():
    """Every blocked token used by this suite is synthesized at runtime. Assert
    that the committed blocklist contains only hashes, never plaintext names."""
    blocklist = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"
    data = json.loads(blocklist.read_text(encoding="utf-8"))
    hashes = data["blocked_hashes"] if isinstance(data, dict) else data

    assert hashes, "blocklist must not be empty"
    for entry in hashes:
        assert isinstance(entry, str)
        assert len(entry) == 64, f"blocklist entry is not a sha256 hex digest: {entry!r}"
        int(entry, 16)  # raises if not valid hex

    assert _blocked_token() not in blocklist.read_text(encoding="utf-8")
