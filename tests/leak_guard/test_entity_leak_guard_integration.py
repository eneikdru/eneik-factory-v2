"""Integration and end-to-end tests for the entity leak-guard gate.

Covers Acceptance Criteria 2 and 3:
  - a fixture branch with a seeded blocked token produces a blocked outcome,
    a clean branch produces an allowed one;
  - the local verification runner aborts before commit on a repository that
    contains a leak, and reports the offending file and line without printing
    the blocked value.

Every fixture is created under pytest's tmp_path; nothing is written into the
repository working tree and no generated artifact is committed.
"""

from __future__ import annotations

import importlib.util
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES_PATH = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"

FIXED_SALT = "integration-fixed-salt"
SEEDED_TOKEN = "ENT-013"


@pytest.fixture(scope="module")
def guard():
    assert GUARD_PATH.is_file(), f"guard script missing at {GUARD_PATH}"
    spec = importlib.util.spec_from_file_location("entity_leak_guard_it", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture()
def blocked_hashes(guard):
    return {guard.salted_digest(SEEDED_TOKEN, FIXED_SALT)}


@pytest.fixture()
def clean_branch(tmp_path):
    root = tmp_path / "clean-branch"
    (root / "src").mkdir(parents=True)
    (root / "src" / "module.py").write_text("value = 1\n", encoding="utf-8")
    (root / "README.md").write_text("# fixture\n", encoding="utf-8")
    return root


@pytest.fixture()
def leaky_branch(tmp_path):
    root = tmp_path / "leaky-branch"
    (root / "src").mkdir(parents=True)
    (root / "src" / "module.py").write_text("value = 1\n", encoding="utf-8")
    (root / "src" / "leak.py").write_text(
        "safe = True\n" + f"name = '{SEEDED_TOKEN}'\n",
        encoding="utf-8",
    )
    return root


# ---------------------------------------------------------------------------
# Integration: registry + audit integration over a fixture branch
# ---------------------------------------------------------------------------


def test_clean_branch_is_allowed(guard, clean_branch, blocked_hashes):
    result = guard.scan_tree(clean_branch, blocked_hashes, FIXED_SALT)
    assert result.outcome is guard.ScanOutcome.CLEAN
    assert result.findings == []


def test_leaky_branch_is_blocked(guard, leaky_branch, blocked_hashes):
    result = guard.scan_tree(leaky_branch, blocked_hashes, FIXED_SALT)
    assert result.outcome is guard.ScanOutcome.LEAK_FOUND
    assert len(result.findings) == 1
    finding = result.findings[0]
    assert finding.path.endswith("leak.py")
    assert finding.line_number == 2


def test_leaky_branch_finding_does_not_echo_blocked_value(guard, leaky_branch, blocked_hashes):
    result = guard.scan_tree(leaky_branch, blocked_hashes, FIXED_SALT)
    rendered = "\n".join(guard.render_finding(f.path, f) for f in result.findings)
    assert "leak.py" in rendered
    assert SEEDED_TOKEN not in rendered


def test_blocked_hashes_file_is_parseable(guard):
    """The shipped blocked-hash registry must itself be well-formed."""
    assert BLOCKED_HASHES_PATH.is_file(), f"missing {BLOCKED_HASHES_PATH}"
    raw = BLOCKED_HASHES_PATH.read_text(encoding="utf-8")
    parsed = guard.parse_blocked_hashes(raw)
    assert isinstance(parsed, set)


# ---------------------------------------------------------------------------
# End-to-end: local verification runner aborts before commit
# ---------------------------------------------------------------------------


def _run_guard_cli(root: Path, blocked_file: Path, salt: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(root),
            "--blocked-hashes",
            str(blocked_file),
            "--salt",
            salt,
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_e2e_runner_aborts_on_leak_and_reports_location(tmp_path, guard, leaky_branch):
    blocked_file = tmp_path / "blocked.txt"
    blocked_file.write_text(guard.salted_digest(SEEDED_TOKEN, FIXED_SALT) + "\n", encoding="utf-8")

    completed = _run_guard_cli(leaky_branch, blocked_file, FIXED_SALT)

    assert completed.returncode != 0, "guard must abort the run when a leak is present"
    combined = completed.stdout + completed.stderr
    assert "leak.py" in combined
    assert ":2" in combined or "line 2" in combined
    assert SEEDED_TOKEN not in combined, "guard must never print the blocked value"


def test_e2e_runner_passes_on_clean_branch(tmp_path, guard, clean_branch):
    blocked_file = tmp_path / "blocked.txt"
    blocked_file.write_text(guard.salted_digest(SEEDED_TOKEN, FIXED_SALT) + "\n", encoding="utf-8")

    completed = _run_guard_cli(clean_branch, blocked_file, FIXED_SALT)

    assert completed.returncode == 0, completed.stderr
    assert SEEDED_TOKEN not in (completed.stdout + completed.stderr)
