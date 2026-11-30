"""End-to-end operator journey for the leak guard.

Covers Acceptance Criterion 3: running the local verification runner on a
repository containing a leak aborts before commit, and the operator sees the
offending file and line without the blocked value being printed.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

import pytest

from conftest import INJECTED_TOKEN


@pytest.fixture()
def leaky_repo(tmp_path: Path) -> Path:
    """A repository-shaped tree with one planted leak on a known line."""

    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "README.md").write_text("# Repo\n", encoding="utf-8")
    leaky = repo / "src" / "Config.java"
    leaky.write_text(
        "class Config {\n"
        "    String a = \"ENT-001\";\n"
        "    String b = \"%s\";\n"
        "}\n" % INJECTED_TOKEN,
        encoding="utf-8",
    )
    return repo


def run_operator_verification(
    guard_script: Path, repo: Path, registry: Path, env: dict
) -> subprocess.CompletedProcess:
    """The exact command an operator runs before committing."""

    return subprocess.run(
        [
            sys.executable,
            str(guard_script),
            "--root",
            str(repo),
            "--registry",
            str(registry),
        ],
        capture_output=True,
        text=True,
        env=env,
        check=False,
    )


def test_operator_run_aborts_before_commit_on_leak(
    leaky_repo: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    process = run_operator_verification(guard_script, leaky_repo, registry_file, subprocess_env)
    # Non-zero exit is the abort signal: the commit hook must not proceed.
    assert process.returncode == 1
    assert "LEAK" in process.stdout
    assert "result: LEAK DETECTED" in process.stdout


def test_operator_sees_offending_file_and_line(
    leaky_repo: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    process = run_operator_verification(guard_script, leaky_repo, registry_file, subprocess_env)
    assert process.returncode == 1
    # The planted token sits on line 3 of src/Config.java.
    assert "Config.java:3" in process.stdout


def test_operator_never_sees_the_blocked_value(
    leaky_repo: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    process = run_operator_verification(guard_script, leaky_repo, registry_file, subprocess_env)
    combined = process.stdout + process.stderr
    assert INJECTED_TOKEN not in combined
    # Only a hash prefix is disclosed, never the digest in full.
    assert "hash_prefix=" in process.stdout


def test_operator_run_passes_on_clean_repository(
    tmp_path: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    repo = tmp_path / "clean-repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "Config.java").write_text(
        "class Config { String a = \"ENT-001\"; }\n", encoding="utf-8"
    )
    process = run_operator_verification(guard_script, repo, registry_file, subprocess_env)
    assert process.returncode == 0
    assert "result: CLEAN" in process.stdout


def test_operator_run_reports_configuration_error_loudly(
    leaky_repo: Path, guard_script: Path, subprocess_env: dict, tmp_path: Path
) -> None:
    process = run_operator_verification(
        guard_script, leaky_repo, tmp_path / "absent.json", subprocess_env
    )
    assert process.returncode == 2
    assert "entity_leak_guard" in process.stderr
