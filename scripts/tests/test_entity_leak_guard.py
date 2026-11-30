"""Falsification tests for the blind SHA-256 leak guard.

Each test proves one acceptance criterion. Hashing is deterministic (no salt,
no randomness), so every assertion is reproducible.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def run_guard(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )


def write_registry(path: Path, names: list[str]) -> Path:
    path.write_text(
        json.dumps({"blocked_hashes": [sha256_hex(n) for n in names]}),
        encoding="utf-8",
    )
    return path


def test_injected_blocked_token_exits_nonzero_and_reports_only_hash(
    tmp_path: Path,
) -> None:
    blocked_name = "ProjectBluebird"
    registry = write_registry(tmp_path / "blocked.json", [blocked_name])
    target = tmp_path / "leak.txt"
    target.write_text("harmless line\nProjectBluebird\nanother line\n", encoding="utf-8")

    result = run_guard("--registry", str(registry), "--root", str(target))

    assert result.returncode == 1, result.stdout + result.stderr
    assert str(target) in result.stdout
    assert ":2:" in result.stdout
    assert sha256_hex(blocked_name)[:12] in result.stdout
    assert blocked_name not in result.stdout
    assert blocked_name not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    registry = write_registry(tmp_path / "blocked.json", ["ProjectBluebird"])
    clean = tmp_path / "clean.txt"
    clean.write_text("nothing to see here\n", encoding="utf-8")

    result = run_guard("--registry", str(registry), "--root", str(clean))

    assert result.returncode == 0, result.stdout + result.stderr
    assert "1 file(s) compared" in result.stdout
    assert "1 blocked hash(es)" in result.stdout


def test_guard_source_and_output_never_contain_plaintext(tmp_path: Path) -> None:
    blocked_name = "ProjectBluebird"
    registry = write_registry(tmp_path / "blocked.json", [blocked_name])
    target = tmp_path / "leak.txt"
    target.write_text(f"prefix {blocked_name} suffix\n", encoding="utf-8")

    result = run_guard("--registry", str(registry), "--root", str(target))

    assert result.returncode == 1
    assert blocked_name not in result.stdout
    assert blocked_name not in result.stderr
    assert blocked_name not in GUARD.read_text(encoding="utf-8")


def test_single_implementation_covers_all_surfaces(tmp_path: Path) -> None:
    blocked_name = "ProjectBluebird"
    registry = write_registry(tmp_path / "blocked.json", [blocked_name])
    surfaces = ["src", "prompts", "logs", "context-bundles"]
    for surface in surfaces:
        directory = tmp_path / surface
        directory.mkdir()
        (directory / "artefact.txt").write_text(
            f"{blocked_name}\n", encoding="utf-8"
        )

    args = ["--registry", str(registry)]
    for surface in surfaces:
        args.extend(["--root", str(tmp_path / surface)])

    result = run_guard(*args)

    assert result.returncode == 1
    for surface in surfaces:
        assert str(tmp_path / surface / "artefact.txt") in result.stdout


def test_registry_rejects_plaintext_entry(tmp_path: Path) -> None:
    registry = tmp_path / "blocked.json"
    registry.write_text(
        json.dumps({"blocked_hashes": ["ProjectBluebird"]}), encoding="utf-8"
    )
    target = tmp_path / "clean.txt"
    target.write_text("clean\n", encoding="utf-8")

    result = run_guard("--registry", str(registry), "--root", str(target))

    assert result.returncode != 0
    assert "non-digest" in result.stderr
    assert "ProjectBluebird" not in result.stdout
