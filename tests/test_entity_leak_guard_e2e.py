"""End-to-end: the local verification runner aborts before commit on a leak.

BARCAN-TAG-06: the operator journey is exercised through the real runner
subprocess. The assertion is that the run aborts before commit and reports
the offending file and line WITHOUT printing the blocked value.
"""

import pathlib
import subprocess
import sys

import pytest


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
RUNNER = REPO_ROOT / "tools" / "entity_leak_guard.py"


@pytest.fixture()
def leaky_repo(tmp_path):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "Leak.java").write_text("// ENT-042 leaked\n", encoding="utf-8")
    (repo / "blocked_hashes.json").write_text(
        '{"hashes": ["' + _digest("ENT-042") + '"]}', encoding="utf-8"
    )
    return repo


def _digest(name: str) -> str:
    import hashlib
    return hashlib.sha256(("e2e-salt-0001" + name).encode("utf-8")).hexdigest()


def test_runner_aborts_before_commit_and_hides_value(leaky_repo):
    proc = subprocess.run(
        [
            sys.executable,
            str(RUNNER),
            "--root",
            str(leaky_repo),
            "--salt",
            "e2e-salt-0001",
            "--blocklist",
            str(leaky_repo / "blocked_hashes.json"),
            "--pre-commit",
        ],
        capture_output=True,
        text=True,
    )
    combined = proc.stdout + proc.stderr
    assert proc.returncode != 0, "runner must abort before commit on a leak"
    assert "Leak.java" in combined
    assert ":1" in combined
    assert "ENT-042" not in combined, "blocked value must never be printed"
