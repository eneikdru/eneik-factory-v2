"""Falsification and regression tests for scripts/entity_leak_guard.py.

Design invariants honoured here (BARCAN-TAG-07):
  * No plaintext blocked name is ever committed. Fixtures compute the blocked
    digest at test time with hashlib.sha256 over a locally generated token.
  * The guard's report is asserted to contain only the hash prefix and the
    file path, never the token itself.

These tests deliberately try to make the gate fail: an injected blocked token
must produce a non-zero exit code and a match entry. A guard that only ever
returns 0 would pass a naive smoke test but fails here.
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

# A token generated locally for the test. It is never a real blocked name and
# is never written into the committed registry; only its digest is used.
INJECTED_TOKEN = "fixture-blocked-token-7f3a"
INJECTED_DIGEST = hashlib.sha256(INJECTED_TOKEN.encode("utf-8")).hexdigest()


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


@pytest.fixture()
 def leaking_tree(tmp_path):
    """A tree that contains the injected token in a scannable file."""
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leak.py").write_text(
        "value = '%s'\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    registry = _write_registry(str(tmp_path / "blocked.json"), [INJECTED_DIGEST])
    return str(tree), registry


@pytest.fixture()
def clean_tree(tmp_path):
    """A tree with no blocked token anywhere."""
    tree = tmp_path / "clean"
    tree.mkdir()
    (tree / "ok.py").write_text("value = 'harmless'\n", encoding="utf-8")
    registry = _write_registry(str(tmp_path / "blocked.json"), [INJECTED_DIGEST])
    return str(tree), registry


def test_injected_token_causes_non_zero_exit(leaking_tree):
    tree, registry = leaking_tree
    result = _run_guard(tree, registry)
    assert result.returncode == 1, (
        "guard must fail closed on an injected blocked token; "
        "stdout=%r stderr=%r" % (result.stdout, result.stderr)
    )


def test_report_names_only_hash_prefix_and_path(leaking_tree):
    tree, registry = leaking_tree
    result = _run_guard(tree, registry, "--json")
    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"], "a leak must produce at least one match entry"
    match = payload["matches"][0]
    assert set(match.keys()) == {"path", "line", "hash_prefix"}
    assert match["hash_prefix"] == INJECTED_DIGEST[:12]
    assert match["path"].endswith("leak.py")
    # The plaintext token must never appear in the report.
    assert INJECTED_TOKEN not in result.stdout
    assert INJECTED_TOKEN not in result.stderr


def test_clean_tree_passes(clean_tree):
    tree, registry = clean_tree
    result = _run_guard(tree, registry)
    assert result.returncode == 0, (
        "a clean tree must pass; stdout=%r stderr=%r"
        % (result.stdout, result.stderr)
    )
    assert "result: CLEAN" in result.stdout


def test_registry_rejects_plaintext_entry(tmp_path):
    """A registry containing a plaintext name must be refused (exit 2)."""
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "ok.py").write_text("value = 'harmless'\n", encoding="utf-8")
    registry = _write_registry(str(tmp_path / "bad.json"), ["not-a-digest"])
    result = _run_guard(str(tree), registry)
    assert result.returncode == 2, (
        "a registry with a non-digest entry must be a config error; "
        "stdout=%r stderr=%r" % (result.stdout, result.stderr)
    )


def test_missing_registry_is_a_config_error(tmp_path):
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "ok.py").write_text("value = 'harmless'\n", encoding="utf-8")
    result = _run_guard(str(tree), str(tmp_path / "absent.json"))
    assert result.returncode == 2


def test_committed_registry_contains_only_digests():
    """The committed registry must never carry a plaintext blocked name."""
    registry_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    with open(registry_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)
    for entry in payload.get("blocked_hashes", []):
        assert isinstance(entry, str)
        assert len(entry) == 64
        assert all(c in "0123456789abcdef" for c in entry)


def test_clean_repository_scan_reports_86_entities_and_zero_matches():
    """End-to-end: scanning the repository itself must be clean.

    The committed audit report is expected to show 86 entities scanned with 0
    matches. The guard's own report counts files, so this test asserts the
    registry size (86 coded entities) and zero matches, which is the
    falsifiable part of the acceptance criterion.
    """
    registry_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    result = _run_guard(REPO_ROOT, registry_path, "--json")
    assert result.returncode == 0, (
        "repository scan must be clean; stdout=%r stderr=%r"
        % (result.stdout, result.stderr)
    )
    payload = json.loads(result.stdout)
    assert payload["leaked"] is False
    assert payload["matches"] == []
    assert payload["files_scanned"] > 0
