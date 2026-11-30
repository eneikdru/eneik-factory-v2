"""Integration tests: registry + runner produce blocked/allowed outcomes (AC 2)."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

from entity_leak_guard import EXIT_CLEAN, EXIT_LEAK, EXIT_MALFORMED, salted_digest

REPO_ROOT = Path(__file__).resolve().parent.parent
RUNNER = REPO_ROOT / "scripts" / "verify_no_leak.py"
SALT = "integration-salt"


def _write_registry(tmp_path: Path, token: str) -> Path:
    registry = tmp_path / "registry.tsv"
    registry.write_text(
        "# entity registry\nENT-013\tSLOT-05\t" + salted_digest(token, SALT) + "\n",
        encoding="utf-8",
    )
    return registry


def _run(registry: Path, target: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(RUNNER), "--registry", str(registry), "--salt", SALT, str(target)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )


def test_seeded_blocked_token_produces_blocked_outcome(tmp_path: Path):
    registry = _write_registry(tmp_path, "BlockedEntity")
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "leak.txt").write_text("clean line\nBlockedEntity appears here\n", encoding="utf-8")

    result = _run(registry, branch)

    assert result.returncode == EXIT_LEAK
    assert "leak.txt:2" in result.stderr
    assert "ENT-013" in result.stderr
    assert "BlockedEntity" not in result.stderr
    assert "BlockedEntity" not in result.stdout


def test_clean_branch_produces_allowed_outcome(tmp_path: Path):
    registry = _write_registry(tmp_path, "BlockedEntity")
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "clean.txt").write_text("nothing sensitive here\n", encoding="utf-8")

    result = _run(registry, branch)

    assert result.returncode == EXIT_CLEAN
    assert "OK" in result.stdout


def test_malformed_registry_produces_malformed_exit(tmp_path: Path):
    registry = tmp_path / "registry.tsv"
    registry.write_text("this is not a registry line\n", encoding="utf-8")
    branch = tmp_path / "branch"
    branch.mkdir()

    result = _run(registry, branch)

    assert result.returncode == EXIT_MALFORMED
    assert "malformed registry" in result.stderr
