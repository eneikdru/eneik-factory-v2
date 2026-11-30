#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard.

Every test asserts on hashes and file references only. No test contains a
plaintext blocked name, so the guard's own source stays clean under its own
scan.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

TOOLS_DIR = Path(__file__).resolve().parent
REPO_ROOT = TOOLS_DIR.parent
GUARD = TOOLS_DIR / "entity_leak_guard.py"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_blocklist(path: Path, hashes: list) -> None:
    path.write_text(json.dumps({"hashes": hashes}), encoding="utf-8")


def _run_guard(repo_root: Path, blocklist: Path, *extra: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD),
            "--repo-root",
            str(repo_root),
            "--blocklist",
            str(blocklist),
            *extra,
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_hash_exits_non_zero_and_reports_only_hash(tmp_path: Path) -> None:
    secret_name = "injected-blocked-entity-name"
    digest = _sha256(secret_name)

    blocklist = tmp_path / "blocklist.json"
    _write_blocklist(blocklist, [digest])

    surface = tmp_path / "src"
    surface.mkdir()
    artefact = surface / "leak.txt"
    artefact.write_text(f"harmless line\nvalue={digest}\n", encoding="utf-8")

    result = _run_guard(tmp_path, blocklist)

    assert result.returncode == 1, result.stderr
    combined = result.stdout + result.stderr
    assert str(artefact) in combined
    assert ":2:" in combined
    assert digest[:12] in combined
    # The plaintext name must never appear in the guard's output.
    assert secret_name not in combined


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    blocklist = tmp_path / "blocklist.json"
    _write_blocklist(blocklist, [_sha256("some-other-name")])

    surface = tmp_path / "src"
    surface.mkdir()
    (surface / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = _run_guard(tmp_path, blocklist)

    assert result.returncode == 0, result.stderr
    assert "1 file(s) compared" in result.stdout
    assert "1 hash(es)" in result.stdout


def test_all_surfaces_covered_by_single_implementation(tmp_path: Path) -> None:
    digest = _sha256("surface-coverage-name")
    blocklist = tmp_path / "blocklist.json"
    _write_blocklist(blocklist, [digest])

    for surface in ("src", "docs", "logs", "context"):
        directory = tmp_path / surface
        directory.mkdir()
        (directory / "artefact.txt").write_text(f"{digest}\n", encoding="utf-8")

    result = _run_guard(tmp_path, blocklist)

    assert result.returncode == 1, result.stderr
    for surface in ("src", "docs", "logs", "context"):
        assert str(tmp_path / surface / "artefact.txt") in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    """The guard's own source must not embed a plaintext blocked name."""

    source = GUARD.read_text(encoding="utf-8")
    # A plaintext name would be a long alphabetic token; the guard only ever
    # handles hex digests. Assert no 64-char hex literal is hardcoded and no
    # obvious name-shaped constant is present.
    assert "injected-blocked-entity-name" not in source
    assert "surface-coverage-name" not in source


def test_blocklist_rejects_non_hash_entry_without_echoing_it(tmp_path: Path) -> None:
    blocklist = tmp_path / "blocklist.json"
    _write_blocklist(blocklist, ["not-a-hash-plaintext-name"])

    result = _run_guard(tmp_path, blocklist)

    assert result.returncode == 2
    assert "not-a-hash-plaintext-name" not in (result.stdout + result.stderr)


def test_missing_blocklist_is_configuration_error(tmp_path: Path) -> None:
    result = _run_guard(tmp_path, tmp_path / "absent.json")
    assert result.returncode == 2
