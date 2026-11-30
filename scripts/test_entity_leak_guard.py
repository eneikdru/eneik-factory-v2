#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked hash into a fixture tree and assert
that the guard (a) reports a leak, (b) exits non-zero, and (c) never prints a
plaintext name. A guard that only passes on a clean tree is not proven to
work; it is proven by failing when it must (BARCAN-TAG-06, Popper D008).

Run with:  python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "Zephyrion-Quasar-77"


def _write_registry(path: str, names) -> None:
    digests = [guard.sha256_hex(name) for name in names]
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)


def _run(root: str, registry: str, *extra: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--registry", registry, *extra],
        capture_output=True,
        text=True,
    )


@pytest.fixture()
def leaking_tree(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "notes.md").write_text(
        "harmless line\nleaked token: %s\n" % BLOCKED_NAME, encoding="utf-8"
    )
    registry = tmp_path / "blocked.json"
    _write_registry(str(registry), [BLOCKED_NAME])
    return str(root), str(registry)


@pytest.fixture()
def clean_tree(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "notes.md").write_text("nothing to see here\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    _write_registry(str(registry), [BLOCKED_NAME])
    return str(root), str(registry)


def test_injected_blocked_token_yields_non_zero_exit(leaking_tree):
    root, registry = leaking_tree
    result = _run(root, registry)
    assert result.returncode == 1, result.stdout + result.stderr


def test_report_names_only_hash_and_path(leaking_tree):
    root, registry = leaking_tree
    result = _run(root, registry, "--json")
    payload = json.loads(result.stdout)

    assert payload["leaked"] is True
    assert payload["matches"], "expected at least one match"
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert len(match["hash_prefix"]) == guard.HASH_PREFIX_LEN
        assert match["path"].endswith("notes.md")

    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_clean_tree_exits_zero(clean_tree):
    root, registry = clean_tree
    result = _run(root, registry)
    assert result.returncode == 0, result.stdout + result.stderr
    assert "CLEAN" in result.stdout


def test_registry_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "blocked.json"
    with open(registry, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [BLOCKED_NAME]}, handle)

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_missing_registry_is_usage_error(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    result = _run(str(root), str(tmp_path / "absent.json"))
    assert result.returncode == 2


def test_scan_counts_files_and_hashes(clean_tree):
    root, registry = clean_tree
    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(root, blocked)
    assert report.files_scanned == 1
    assert report.hashes_compared > 0
    assert report.leaked is False
