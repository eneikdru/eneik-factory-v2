"""Integration tests: registry + audit wiring over a fixture branch.

A fixture branch with a seeded blocked token must produce a blocked outcome;
a clean branch must produce an allowed outcome.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))

from entity_leak_guard import EXIT_CLEAN, EXIT_LEAK, salted_digest  # noqa: E402
from verify_no_leak import run  # noqa: E402

SALT = "fixed-integration-salt"
BLOCKED = "SeededBlockedToken"


def _write_registry(path: Path) -> None:
    path.write_text(
        "# digest registry\n" + salted_digest(BLOCKED, SALT) + "\n",
        encoding="utf-8",
    )


def _git(repo: Path, *args: str) -> None:
    subprocess.run(
        ["git", *args],
        cwd=repo,
        check=True,
        capture_output=True,
        text=True,
    )


def _init_repo(repo: Path) -> None:
    _git(repo, "init", "-q")
    _git(repo, "config", "user.email", "qa@example.invalid")
    _git(repo, "config", "user.name", "QA")


def test_blocked_branch_produces_blocked_outcome(tmp_path: Path, capsys):
    repo = tmp_path / "repo"
    repo.mkdir()
    _init_repo(repo)
    registry = repo / "registry.txt"
    _write_registry(registry)
    leaked = repo / "leaked.txt"
    leaked.write_text("clean line\n" + BLOCKED + "\n", encoding="utf-8")

    code = run(str(registry), SALT, [str(leaked)])
    captured = capsys.readouterr()

    assert code == EXIT_LEAK
    assert "ABORT" in captured.err
    assert f"{leaked}:2" in captured.err
    assert BLOCKED not in captured.err
    assert BLOCKED not in captured.out


def test_clean_branch_produces_allowed_outcome(tmp_path: Path, capsys):
    repo = tmp_path / "repo"
    repo.mkdir()
    _init_repo(repo)
    registry = repo / "registry.txt"
    _write_registry(registry)
    clean = repo / "clean.txt"
    clean.write_text("nothing to see here\n", encoding="utf-8")

    code = run(str(registry), SALT, [str(clean)])
    captured = capsys.readouterr()

    assert code == EXIT_CLEAN
    assert "clean" in captured.out
    assert captured.err == ""


def test_missing_registry_is_usage_error(tmp_path: Path):
    missing = tmp_path / "absent.txt"
    code = run(str(missing), SALT, [])
    assert code == 2


def test_malformed_registry_is_usage_error(tmp_path: Path):
    registry = tmp_path / "registry.txt"
    registry.write_text("garbage\n", encoding="utf-8")
    code = run(str(registry), SALT, [])
    assert code == 2
