"""End-to-end operator journey: runner aborts before commit on a leak (AC 3)."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

from entity_leak_guard import EXIT_LEAK, salted_digest

REPO_ROOT = Path(__file__).resolve().parent.parent
RUNNER = REPO_ROOT / "scripts" / "verify_no_leak.py"
SALT = "e2e-salt"


def test_operator_journey_aborts_before_commit_and_reports_location(tmp_path: Path):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "module.py").write_text(
        "def f():\n    return 'LeakyName'\n",
        encoding="utf-8",
    )
    registry = tmp_path / "registry.tsv"
    registry.write_text(
        "ENT-086\tSLOT-12\t" + salted_digest("LeakyName", SALT) + "\n",
        encoding="utf-8",
    )

    result = subprocess.run(
        [sys.executable, str(RUNNER), "--registry", str(registry), "--salt", SALT, str(repo)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )

    assert result.returncode == EXIT_LEAK
    assert "module.py:2" in result.stderr
    assert "ENT-086" in result.stderr
    assert "ABORT" in result.stderr
    assert "LeakyName" not in result.stderr
    assert "LeakyName" not in result.stdout
