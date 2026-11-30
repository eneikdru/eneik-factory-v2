"""End-to-end tests: the operator journey through the local verification runner.

Covers Acceptance Criterion 3: running the local verification runner on a
repository containing a leak aborts before commit, and the operator sees the
offending file and line without the blocked value being printed.

The runner is invoked as a real subprocess so the exit code and stream
contents are exactly what an operator would observe.
"""

from __future__ import annotations

import os
import subprocess
import sys

import pytest

from conftest import BLOCKED_TOKEN, CLEAN_TOKEN, write_registry

_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_RUNNER = os.path.join(_SCRIPTS_DIR, "verify_no_leak.py")


def _run_runner(root: str, registry: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, _RUNNER, "--root", root, "--registry", registry],
        capture_output=True,
        text=True,
        timeout=120,
    )


def test_runner_aborts_on_leak_and_hides_value(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "leaky.py").write_text(
        "a = 1\nb = 2\nsecret = \"%s\"\n" % BLOCKED_TOKEN, encoding="utf-8"
    )

    result = _run_runner(str(repo), registry)

    assert result.returncode == 1, result.stderr
    combined = result.stdout + result.stderr
    assert "ABORT" in combined
    assert "leaky.py" in combined
    assert "line 3" in combined
    assert BLOCKED_TOKEN not in combined


def test_runner_allows_clean_repository(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "clean.py").write_text(
        "value = \"%s\"\n" % CLEAN_TOKEN, encoding="utf-8"
    )

    result = _run_runner(str(repo), registry)

    assert result.returncode == 0, result.stderr
    assert "clean" in result.stdout.lower()


def test_runner_returns_two_on_bad_registry(tmp_path):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "x.py").write_text("x = 1\n", encoding="utf-8")

    result = _run_runner(str(repo), str(tmp_path / "absent.json"))

    assert result.returncode == 2
    assert "verify_no_leak" in result.stderr


def test_runner_reports_every_leak_without_plaintext(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "one.py").write_text(BLOCKED_TOKEN, encoding="utf-8")
    (repo / "two.md").write_text("# %s\n" % BLOCKED_TOKEN, encoding="utf-8")

    result = _run_runner(str(repo), registry)

    combined = result.stdout + result.stderr
    assert result.returncode == 1
    assert "one.py" in combined
    assert "two.md" in combined
    assert BLOCKED_TOKEN not in combined
