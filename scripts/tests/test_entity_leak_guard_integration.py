"""Integration + end-to-end tests for the anonymisation leak-guard gate.

BARCAN-TAG-06: exercises the guard as the operator actually runs it, against
fixture repositories on disk. A seeded blocked token must produce a blocked
outcome; a clean repository must produce an allowed one; a leak must abort
before commit and report file+line without printing the blocked value.
"""

from __future__ import annotations

import hashlib
import importlib.util
import subprocess
import sys
from pathlib import Path

import pytest


GUARD_PATH = Path(__file__).resolve().parents[1] / "entity_leak_guard.py"
FIXED_SALT = "integration-test-salt-0001"
BLOCKED_TOKEN = "ENT-042"


@pytest.fixture(scope="module")
def guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard_it", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def _digest(token: str, salt: str = FIXED_SALT) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def _make_repo(root: Path, *, leak: bool) -> Path:
    repo = root / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "clean.py").write_text("print('ok')\n", encoding="utf-8")
    if leak:
        (repo / "src" / "leaky.py").write_text(
            f"# {BLOCKED_TOKEN}\nprint('bad')\n", encoding="utf-8"
        )
    blocked_file = root / "blocked_hashes.txt"
    blocked_file.write_text(_digest(BLOCKED_TOKEN) + "\n", encoding="utf-8")
    return repo


# ---------------------------------------------------------------------------
# Integration: registry + audit integration via the guard entry point
# ---------------------------------------------------------------------------


def test_seeded_blocked_token_produces_blocked_outcome(guard, tmp_path):
    repo = _make_repo(tmp_path, leak=True)
    blocked = guard.parse_blocked_hashes(
        (tmp_path / "blocked_hashes.txt").read_text(encoding="utf-8")
    )
    leaks = guard.scan_paths([repo], blocked, FIXED_SALT)
    code = guard.exit_code_for(leaks=leaks, malformed=False)
    assert code == 1, "seeded blocked token must block the PR"


def test_clean_branch_produces_allowed_outcome(guard, tmp_path):
    repo = _make_repo(tmp_path, leak=False)
    blocked = guard.parse_blocked_hashes(
        (tmp_path / "blocked_hashes.txt").read_text(encoding="utf-8")
    )
    leaks = guard.scan_paths([repo], blocked, FIXED_SALT)
    code = guard.exit_code_for(leaks=leaks, malformed=False)
    assert code == 0, "clean branch must be allowed"


def test_malformed_blocked_file_blocks_with_distinct_code(guard, tmp_path):
    repo = _make_repo(tmp_path, leak=False)
    bad = tmp_path / "bad_hashes.txt"
    bad.write_text("this-is-not-a-digest\n", encoding="utf-8")
    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes(bad.read_text(encoding="utf-8"))
    code = guard.exit_code_for(leaks=[], malformed=True)
    assert code == 2


# ---------------------------------------------------------------------------
# End-to-end: operator journey through the CLI runner
# ---------------------------------------------------------------------------


def _run_cli(repo: Path, blocked_file: Path, salt: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(repo),
            "--blocked-hashes",
            str(blocked_file),
            "--salt",
            salt,
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_e2e_leak_aborts_before_commit_and_reports_location(tmp_path):
    repo = _make_repo(tmp_path, leak=True)
    blocked_file = tmp_path / "blocked_hashes.txt"

    result = _run_cli(repo, blocked_file, FIXED_SALT)

    assert result.returncode == 1, "run must abort before commit on a leak"
    combined = result.stdout + result.stderr
    assert "leaky.py" in combined, "operator must see the offending file"
    assert ":1" in combined, "operator must see the offending line"
    assert BLOCKED_TOKEN not in combined, "blocked value must never be printed"


def test_e2e_clean_repo_exits_zero(tmp_path):
    repo = _make_repo(tmp_path, leak=False)
    blocked_file = tmp_path / "blocked_hashes.txt"

    result = _run_cli(repo, blocked_file, FIXED_SALT)

    assert result.returncode == 0, result.stderr
    assert BLOCKED_TOKEN not in (result.stdout + result.stderr)


def test_e2e_malformed_blocked_file_exits_two(tmp_path):
    repo = _make_repo(tmp_path, leak=False)
    bad = tmp_path / "bad_hashes.txt"
    bad.write_text("not-a-digest\n", encoding="utf-8")

    result = _run_cli(repo, bad, FIXED_SALT)

    assert result.returncode == 2, result.stderr
