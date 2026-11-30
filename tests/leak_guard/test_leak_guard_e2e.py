"""End-to-end test of the local verification runner.

Given a repository containing a leak, when the runner executes, then it
aborts before commit and the operator sees the offending file and line
without the blocked value being printed.

Run with:  python -m pytest tests/leak_guard -q
"""

from __future__ import annotations

import importlib.util
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


SALT = "e2e-fixed-salt"
BLOCKED_TOKEN = "ENT-042"


def _run_guard(guard, repo: Path, salt: str, blocked: set[str]) -> subprocess.CompletedProcess:
    """Invoke the guard as a real subprocess so exit codes are observed."""
    blocked_file = repo / "blocked_hashes.txt"
    blocked_file.write_text("\n".join(sorted(blocked)) + "\n", encoding="utf-8")
    return subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(repo),
            "--salt",
            salt,
            "--blocked-hashes",
            str(blocked_file),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_runner_aborts_before_commit_on_leak(guard, tmp_path):
    blocked = {guard.salted_digest(BLOCKED_TOKEN, SALT)}
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "Leaky.java").write_text(
        "class Leaky {\n  // " + BLOCKED_TOKEN + "\n}\n", encoding="utf-8"
    )
    result = _run_guard(guard, repo, SALT, blocked)
    assert result.returncode == 1, result.stderr
    combined = result.stdout + result.stderr
    assert "Leaky.java" in combined
    assert ":2" in combined
    assert BLOCKED_TOKEN not in combined


def test_runner_passes_on_clean_repo(guard, tmp_path):
    blocked = {guard.salted_digest(BLOCKED_TOKEN, SALT)}
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "Clean.java").write_text("class Clean {}\n", encoding="utf-8")
    result = _run_guard(guard, repo, SALT, blocked)
    assert result.returncode == 0, result.stderr


def test_runner_reports_malformed_blocked_file_as_exit_two(guard, tmp_path):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "a.txt").write_text("clean\n", encoding="utf-8")
    bad = repo / "bad.txt"
    bad.write_text("not-a-digest\n", encoding="utf-8")
    result = subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(repo),
            "--salt",
            SALT,
            "--blocked-hashes",
            str(bad),
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 2
