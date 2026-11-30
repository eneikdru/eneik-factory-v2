#!/usr/bin/env python3
"""End-to-end operator-journey test for the blind entity leak guard.

Simulates the local verification runner: an operator runs the guard as a
subprocess against a repository that contains a leak. The run must abort
(non-zero exit) before any commit, and the operator must see the offending
file and line without the blocked value being printed.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard_e2e.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

GUARD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")


def _sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@pytest.fixture()
def repo_with_leak(tmp_path):
    blocked_token = "ENT-042"
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "leaky.py").write_text(
        "# header\nvalue = '%s'\n" % blocked_token, encoding="utf-8"
    )
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_sha256_hex(blocked_token)]}),
        encoding="utf-8",
    )
    return repo, registry, blocked_token


@pytest.fixture()
def clean_repo(tmp_path):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "clean.py").write_text("value = 'ENT-001'\n", encoding="utf-8")
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_sha256_hex("ENT-042")]}),
        encoding="utf-8",
    )
    return repo, registry


def _run(repo, registry):
    return subprocess.run(
        [sys.executable, GUARD, "--root", str(repo), "--registry", str(registry)],
        capture_output=True,
        text=True,
        check=False,
    )


def test_leaky_repo_aborts_before_commit(repo_with_leak):
    repo, registry, _ = repo_with_leak

    result = _run(repo, registry)

    # Non-zero exit is the gate: the operator's runner must abort.
    assert result.returncode == 1


def test_leaky_repo_shows_file_and_line(repo_with_leak):
    repo, registry, _ = repo_with_leak

    result = _run(repo, registry)

    assert "leaky.py:2" in result.stdout


def test_leaky_repo_never_prints_blocked_value(repo_with_leak):
    repo, registry, blocked_token = repo_with_leak

    result = _run(repo, registry)

    assert blocked_token not in result.stdout
    assert blocked_token not in result.stderr


def test_clean_repo_allows_commit(clean_repo):
    repo, registry = clean_repo

    result = _run(repo, registry)

    assert result.returncode == 0
    assert "result: CLEAN" in result.stdout


def test_missing_registry_aborts_with_config_error(clean_repo, tmp_path):
    repo, _ = clean_repo

    result = _run(repo, tmp_path / "missing.json")

    assert result.returncode == 2
    assert "entity_leak_guard" in result.stderr
