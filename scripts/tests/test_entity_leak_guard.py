"""Falsification and regression tests for the blind entity leak guard.

These tests deliberately try to break the guard rather than confirm it works
on a clean tree (BARCAN-TAG-06, Popper D008). Every assertion is about the
gate's *refusal* behaviour: a blocked token injected into a fixture must
produce a non-zero exit code and a report that names only the hash prefix and
file path, never the plaintext name.

Run with:
    python3 -m pytest scripts/tests/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys

import pytest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# A synthetic blocked name used only inside test fixtures. It is never written
# into the repository tree; it exists solely to be hashed and injected.
BLOCKED_NAME = "ZephyrQuartzFixtureToken"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


def _write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def _run_guard(root: str, registry: str, *extra: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--registry", registry, *extra],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_is_detected(tmp_path):
    """A blocked token planted in a fixture must make the gate refuse."""
    registry = _write_registry(str(tmp_path / "registry.json"), [BLOCKED_HASH])
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leak.py").write_text(
        "value = '%s'\n" % BLOCKED_NAME, encoding="utf-8"
    )

    result = _run_guard(str(tree), registry)

    assert result.returncode == 1, result.stdout + result.stderr
    assert "LEAK DETECTED" in result.stdout


def test_report_names_only_hash_and_path(tmp_path):
    """The report must never echo the plaintext blocked name."""
    registry = _write_registry(str(tmp_path / "registry.json"), [BLOCKED_HASH])
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leak.py").write_text(
        "value = '%s'\n" % BLOCKED_NAME, encoding="utf-8"
    )

    result = _run_guard(str(tree), registry, "--json")

    assert result.returncode == 1
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr

    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"], "expected at least one match"
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert match["hash_prefix"] == BLOCKED_HASH[:12]
        assert match["path"].endswith("leak.py")


def test_clean_tree_passes(tmp_path):
    """A tree with no blocked token must exit 0."""
    registry = _write_registry(str(tmp_path / "registry.json"), [BLOCKED_HASH])
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("value = 'harmless'\n", encoding="utf-8")

    result = _run_guard(str(tree), registry)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "result: CLEAN" in result.stdout


def test_malformed_registry_is_rejected(tmp_path):
    """A registry containing a plaintext entry must be refused (exit 2)."""
    registry = tmp_path / "registry.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [BLOCKED_NAME]}), encoding="utf-8"
    )
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("value = 'harmless'\n", encoding="utf-8")

    result = _run_guard(str(tree), str(registry))

    assert result.returncode == 2
    assert "plaintext" in result.stderr.lower()


def test_missing_registry_is_rejected(tmp_path):
    """A missing registry is a configuration error, not a silent pass."""
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("value = 'harmless'\n", encoding="utf-8")

    result = _run_guard(str(tree), str(tmp_path / "absent.json"))

    assert result.returncode == 2


def test_quiet_mode_relies_on_exit_code(tmp_path):
    """--quiet must suppress output but still fail on a leak."""
    registry = _write_registry(str(tmp_path / "registry.json"), [BLOCKED_HASH])
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leak.py").write_text(
        "value = '%s'\n" % BLOCKED_NAME, encoding="utf-8"
    )

    result = _run_guard(str(tree), registry, "--quiet")

    assert result.returncode == 1
    assert result.stdout.strip() == ""


def test_committed_registry_contains_only_digests():
    """The shipped registry must never contain a plaintext name."""
    registry_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    with open(registry_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    entries = payload.get("blocked_hashes", [])
    for entry in entries:
        assert isinstance(entry, str)
        assert len(entry) == 64
        assert all(c in "0123456789abcdef" for c in entry)
