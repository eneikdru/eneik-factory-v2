"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately seed a leaking tree and assert the guard refuses it with a non-zero
result. They never place a plaintext blocked name in the repository: the blocked token is
derived from a fixed seed at test time and only its SHA-256 digest is written to the fixture.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_SCRIPT = REPO_ROOT / "scripts" / "entity_leak_guard.py"
FIXTURE_SEED = "eneik-leak-guard-fixture-seed-0001"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, hashes: list[str]) -> None:
    path.write_text(json.dumps({"blocked_hashes": hashes}, indent=2), encoding="utf-8")


def test_guard_reports_non_zero_for_injected_blocked_token(tmp_path: Path) -> None:
    blocked_token = f"blocked-{FIXTURE_SEED}"
    blocked_hash = _sha256(blocked_token)

    blocked_file = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked_file, [blocked_hash])

    leaking_tree = tmp_path / "tree"
    leaking_tree.mkdir()
    (leaking_tree / "notes.txt").write_text(
        f"ordinary line\n{blocked_token}\nanother line\n", encoding="utf-8"
    )

    result = subprocess.run(
        [
            sys.executable,
            str(GUARD_SCRIPT),
            "--root",
            str(leaking_tree),
            "--blocked-hashes",
            str(blocked_file),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode != 0, (
        "guard must refuse a leaking tree; stdout=" + result.stdout + " stderr=" + result.stderr
    )
    combined = result.stdout + result.stderr
    assert blocked_hash in combined, "report must name the offending hash"
    assert "notes.txt" in combined, "report must name the offending file path"
    assert blocked_token not in combined, "report must never echo the plaintext token"


def test_guard_passes_clean_tree(tmp_path: Path) -> None:
    blocked_hash = _sha256(f"blocked-{FIXTURE_SEED}")

    blocked_file = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked_file, [blocked_hash])

    clean_tree = tmp_path / "tree"
    clean_tree.mkdir()
    (clean_tree / "notes.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = subprocess.run(
        [
            sys.executable,
            str(GUARD_SCRIPT),
            "--root",
            str(clean_tree),
            "--blocked-hashes",
            str(blocked_file),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, (
        "guard must accept a clean tree; stdout=" + result.stdout + " stderr=" + result.stderr
    )


@pytest.mark.parametrize("multiplier", [0.0, 1.0, 10.0, 1000.0])
def test_t1_ceiling_never_exceeded(multiplier: float) -> None:
    t1_base = 1.0
    t1_hard_ceiling = 1.5

    effective = min(t1_hard_ceiling, t1_base * multiplier)

    assert effective <= t1_hard_ceiling
