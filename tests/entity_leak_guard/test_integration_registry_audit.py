"""Integration tests: registry + audit integration of the leak guard.

Covers Acceptance Criterion 2: a fixture branch with a seeded blocked token
produces a blocked PR outcome, and a clean branch produces an allowed one.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

from conftest import INJECTED_TOKEN, salted_digest, write_registry


BLOCKED = "BLOCKED"
ALLOWED = "ALLOWED"


def run_guard(guard_script: Path, root: Path, registry: Path, env: dict) -> subprocess.CompletedProcess:
    """Run the guard as the CI gate would and return the completed process."""

    return subprocess.run(
        [
            sys.executable,
            str(guard_script),
            "--root",
            str(root),
            "--registry",
            str(registry),
            "--json",
        ],
        capture_output=True,
        text=True,
        env=env,
        check=False,
    )


def gate_outcome(process: subprocess.CompletedProcess) -> str:
    """Map the guard exit code to the PR gate outcome."""

    if process.returncode == 0:
        return ALLOWED
    if process.returncode == 1:
        return BLOCKED
    raise AssertionError(
        "guard exited with configuration error %d: %s"
        % (process.returncode, process.stderr)
    )


@pytest.fixture()
def fixture_branch(tmp_path: Path) -> Path:
    """A minimal fixture branch tree with a source file and a doc file."""

    branch = tmp_path / "branch"
    (branch / "src").mkdir(parents=True)
    (branch / "docs").mkdir(parents=True)
    (branch / "src" / "Service.java").write_text(
        "class Service { String id = \"ENT-001\"; }\n", encoding="utf-8"
    )
    (branch / "docs" / "notes.md").write_text(
        "# Notes\n\nCoded entities only.\n", encoding="utf-8"
    )
    return branch


def test_seeded_blocked_token_blocks_the_pr(
    fixture_branch: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    (fixture_branch / "src" / "Leak.java").write_text(
        "class Leak { String name = \"%s\"; }\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    process = run_guard(guard_script, fixture_branch, registry_file, subprocess_env)
    assert gate_outcome(process) == BLOCKED
    payload = json.loads(process.stdout)
    assert payload["leaked"] is True
    assert payload["matches"], "a blocked outcome must name at least one match"
    assert any(m["path"].endswith("Leak.java") for m in payload["matches"])


def test_clean_branch_is_allowed(
    fixture_branch: Path, guard_script: Path, registry_file: Path, subprocess_env: dict
) -> None:
    process = run_guard(guard_script, fixture_branch, registry_file, subprocess_env)
    assert gate_outcome(process) == ALLOWED
    payload = json.loads(process.stdout)
    assert payload["leaked"] is False
    assert payload["matches"] == []
    assert payload["files_scanned"] >= 2


def test_registry_without_the_token_allows_a_branch_that_contains_it(
    fixture_branch: Path, guard_script: Path, clean_registry_file: Path, subprocess_env: dict
) -> None:
    """Control: the block is driven by the registry, not by the token's shape."""

    (fixture_branch / "src" / "Leak.java").write_text(
        "class Leak { String name = \"%s\"; }\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    process = run_guard(guard_script, fixture_branch, clean_registry_file, subprocess_env)
    assert gate_outcome(process) == ALLOWED


def test_registry_loaded_from_disk_matches_seeded_digest(
    guard_script: Path, registry_file: Path, subprocess_env: dict, tmp_path: Path
) -> None:
    """The audit path reads the registry from disk, not from memory."""

    branch = tmp_path / "branch2"
    branch.mkdir()
    (branch / "a.txt").write_text(INJECTED_TOKEN + "\n", encoding="utf-8")
    process = run_guard(guard_script, branch, registry_file, subprocess_env)
    assert process.returncode == 1
    payload = json.loads(process.stdout)
    assert payload["registry_size"] == 1
    assert payload["matches"][0]["hash_prefix"] == salted_digest(INJECTED_TOKEN)[:12]


def test_malformed_registry_is_a_configuration_error_not_a_pass(
    fixture_branch: Path, guard_script: Path, subprocess_env: dict, tmp_path: Path
) -> None:
    bad = write_registry(tmp_path / "bad.json", ["plaintext-name"])
    process = run_guard(guard_script, fixture_branch, bad, subprocess_env)
    assert process.returncode == 2
    assert "plaintext" in process.stderr.lower() or "digest" in process.stderr.lower()
