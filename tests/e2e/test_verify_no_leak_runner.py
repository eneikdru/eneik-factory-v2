"""End-to-end test of the operator journey.

Given a repository containing a leak, when the local verification runner is
executed, then the run aborts before commit and the operator sees the offending
file and line without the blocked value being printed.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[2] / "scripts"
sys.path.insert(0, str(SCRIPTS))

from entity_leak_guard import salted_digest  # noqa: E402

SALT = "fixed-e2e-salt"
BLOCKED = "E2EBlockedEntity"


def _git(repo: Path, *args: str) -> None:
    subprocess.run(
        ["git", *args],
        cwd=repo,
        check=True,
        capture_output=True,
        text=True,
    )


def _prepare_repo(tmp_path: Path) -> Path:
    repo = tmp_path / "repo"
    repo.mkdir()
    _git(repo, "init", "-q")
    _git(repo, "config", "user.email", "qa@example.invalid")
    _git(repo, "config", "user.name", "QA")
    (repo / "registry.txt").write_text(
        salted_digest(BLOCKED, SALT) + "\n", encoding="utf-8"
    )
    return repo


def _run_runner(repo: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(SCRIPTS / "verify_no_leak.py"),
            "--registry",
            str(repo / "registry.txt"),
            "--salt",
            SALT,
        ],
        cwd=repo,
        capture_output=True,
        text=True,
        check=False,
    )


def test_runner_aborts_before_commit_on_leak(tmp_path: Path):
    repo = _prepare_repo(tmp_path)
    leaked = repo / "src.txt"
    leaked.write_text("ok\n" + BLOCKED + "\n", encoding="utf-8")
    _git(repo, "add", "src.txt")

    result = _run_runner(repo)

    assert result.returncode == 1
    assert "ABORT" in result.stderr
    assert "src.txt:2" in result.stderr
    assert BLOCKED not in result.stderr
    assert BLOCKED not in result.stdout

    # The commit must not have happened: nothing is committed yet.
    log = subprocess.run(
        ["git", "log", "--oneline"],
        cwd=repo,
        capture_output=True,
        text=True,
        check=False,
    )
    assert log.stdout.strip() == ""


def test_runner_allows_clean_staged_set(tmp_path: Path):
    repo = _prepare_repo(tmp_path)
    clean = repo / "src.txt"
    clean.write_text("nothing blocked here\n", encoding="utf-8")
    _git(repo, "add", "src.txt")

    result = _run_runner(repo)

    assert result.returncode == 0
    assert "clean" in result.stdout
    assert result.stderr == ""
