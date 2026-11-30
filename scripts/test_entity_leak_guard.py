#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

Run with: python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_hash_file(tmp_path: Path, names: list[str]) -> Path:
    hash_file = tmp_path / "blocked_hashes.json"
    hash_file.write_text(
        json.dumps({"hashes": [_sha256(n) for n in names]}), encoding="utf-8"
    )
    return hash_file


def _run(tmp_path: Path, hash_file: Path, target: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD),
            "--root",
            str(tmp_path),
            "--hash-file",
            str(hash_file),
            str(target),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_exits_non_zero_and_reports_only_hash(tmp_path: Path) -> None:
    blocked_name = "ZephyrionQuasar"
    hash_file = _write_hash_file(tmp_path, [blocked_name])
    artefact = tmp_path / "artefact.txt"
    artefact.write_text("clean line\ncontains ZephyrionQuasar here\n", encoding="utf-8")

    result = _run(tmp_path, hash_file, artefact)

    assert result.returncode == 1, result.stderr
    assert blocked_name not in result.stdout
    assert blocked_name not in result.stderr
    assert "LEAK" in result.stdout
    assert ":2 " in result.stdout
    assert _sha256(blocked_name)[:12] in result.stdout


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    hash_file = _write_hash_file(tmp_path, ["ZephyrionQuasar"])
    artefact = tmp_path / "clean.txt"
    artefact.write_text("nothing to see here\n", encoding="utf-8")

    result = _run(tmp_path, hash_file, artefact)

    assert result.returncode == 0, result.stderr
    assert "scanned 1 files, compared 1 hashes" in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name(tmp_path: Path) -> None:
    blocked_name = "ZephyrionQuasar"
    hash_file = _write_hash_file(tmp_path, [blocked_name])
    source = GUARD.read_text(encoding="utf-8")

    assert blocked_name not in source
    assert blocked_name not in hash_file.read_text(encoding="utf-8")


def test_single_implementation_covers_multiple_surfaces(tmp_path: Path) -> None:
    blocked_name = "ZephyrionQuasar"
    hash_file = _write_hash_file(tmp_path, [blocked_name])
    for surface in ("code", "prompts", "logs", "context"):
        directory = tmp_path / surface
        directory.mkdir()
        (directory / "sample.txt").write_text(
            f"prefix {blocked_name} suffix\n", encoding="utf-8"
        )

    result = _run(tmp_path, hash_file, tmp_path)

    assert result.returncode == 1, result.stderr
    for surface in ("code", "prompts", "logs", "context"):
        assert surface in result.stdout
    assert blocked_name not in result.stdout


def test_missing_hash_file_is_a_hard_error(tmp_path: Path) -> None:
    artefact = tmp_path / "clean.txt"
    artefact.write_text("clean\n", encoding="utf-8")
    missing = tmp_path / "does-not-exist.json"

    result = _run(tmp_path, missing, artefact)

    assert result.returncode == 2
    assert "ERROR" in result.stderr
