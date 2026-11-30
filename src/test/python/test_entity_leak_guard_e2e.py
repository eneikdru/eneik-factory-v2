"""End-to-end operator journey for entity_leak_guard.

Role: BARCAN-TAG-06 (QA Automation).
Runs the guard as a subprocess against a repository fixture containing a leak
and asserts that the run aborts before commit, reports the offending file and
line, and never prints the blocked value.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _salted_digest(salt: str, token: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def _run_guard(args, cwd):
    return subprocess.run(
        [sys.executable, str(GUARD_PATH), *args],
        cwd=str(cwd),
        capture_output=True,
        text=True,
        check=False,
    )


def test_e2e_leak_aborts_and_reports_location_without_value(tmp_path):
    salt = "e2e-salt"
    token = "ENT-099"
    digest = _salted_digest(salt, token)

    repo = tmp_path / "repo"
    repo.mkdir()
    blocked_file = repo / "blocked_hashes.json"
    blocked_file.write_text(json.dumps({"hashes": [digest]}), encoding="utf-8")

    leaky = repo / "leaky.txt"
    leaky.write_text(f"first line\nsecond line with {token}\n", encoding="utf-8")

    result = _run_guard(
        [
            "--salt",
            salt,
            "--blocked-hashes",
            str(blocked_file),
            str(repo),
        ],
        cwd=repo,
    )

    assert result.returncode == 1, (
        f"guard must abort before commit on a leak; stdout={result.stdout!r} "
        f"stderr={result.stderr!r}"
    )
    combined = result.stdout + result.stderr
    assert "leaky.txt" in combined, "operator must see the offending file"
    assert "2" in combined, "operator must see the offending line number"
    assert token not in combined, "blocked value must never be printed"


def test_e2e_clean_repo_passes(tmp_path):
    salt = "e2e-salt"
    digest = _salted_digest(salt, "ENT-099")

    repo = tmp_path / "repo"
    repo.mkdir()
    blocked_file = repo / "blocked_hashes.json"
    blocked_file.write_text(json.dumps({"hashes": [digest]}), encoding="utf-8")
    (repo / "clean.txt").write_text("ENT-001 coded reference\n", encoding="utf-8")

    result = _run_guard(
        [
            "--salt",
            salt,
            "--blocked-hashes",
            str(blocked_file),
            str(repo),
        ],
        cwd=repo,
    )

    assert result.returncode == 0, (
        f"clean repo must pass; stdout={result.stdout!r} stderr={result.stderr!r}"
    )
