"""End-to-end test of the local verification runner.

BARCAN-TAG-06: the operator journey is the acceptance surface. We run the real
script as a subprocess against a repository containing a leak and assert that
(a) it aborts before commit, (b) the operator sees file and line, and (c) the
blocked value itself is never printed.
"""

import json
import os
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _run_guard(args, cwd, env=None):
    merged = dict(os.environ)
    if env:
        merged.update(env)
    return subprocess.run(
        [sys.executable, str(GUARD_PATH), *args],
        cwd=str(cwd),
        env=merged,
        capture_output=True,
        text=True,
        timeout=120,
    )


@pytest.fixture()
def repo_with_leak(tmp_path):
    salt = "e2e-salt"
    blocked_token = "ENT-042"
    import hashlib

    digest = hashlib.sha256((salt + blocked_token).encode("utf-8")).hexdigest()
    hashes = tmp_path / "blocked_hashes.json"
    hashes.write_text(json.dumps([digest]), encoding="utf-8")

    target = tmp_path / "repo"
    target.mkdir()
    (target / "leaky.txt").write_text(
        "line one\nline two\nsecret ENT-042 here\n", encoding="utf-8"
    )
    return target, hashes, salt, blocked_token


def test_runner_aborts_before_commit_on_leak(repo_with_leak):
    target, hashes, salt, blocked_token = repo_with_leak
    proc = _run_guard(
        ["--blocked-hashes", str(hashes), "--salt", salt, "--path", str(target)],
        cwd=target,
    )
    assert proc.returncode == 1, proc.stderr
    combined = proc.stdout + proc.stderr
    assert "leaky.txt" in combined
    assert ":3" in combined
    assert blocked_token not in combined, "the blocked value must never be printed"


def test_runner_allows_clean_repository(tmp_path):
    salt = "e2e-salt"
    import hashlib

    digest = hashlib.sha256((salt + "ENT-042").encode("utf-8")).hexdigest()
    hashes = tmp_path / "blocked_hashes.json"
    hashes.write_text(json.dumps([digest]), encoding="utf-8")

    target = tmp_path / "repo"
    target.mkdir()
    (target / "clean.txt").write_text("nothing here\n", encoding="utf-8")

    proc = _run_guard(
        ["--blocked-hashes", str(hashes), "--salt", salt, "--path", str(target)],
        cwd=target,
    )
    assert proc.returncode == 0, proc.stderr


def test_runner_reports_config_error_with_exit_two(tmp_path):
    target = tmp_path / "repo"
    target.mkdir()
    (target / "clean.txt").write_text("nothing here\n", encoding="utf-8")

    proc = _run_guard(
        [
            "--blocked-hashes",
            str(tmp_path / "missing.json"),
            "--salt",
            "e2e-salt",
            "--path",
            str(target),
        ],
        cwd=target,
    )
    assert proc.returncode == 2, proc.stderr
