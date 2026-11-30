"""End-to-end test of the operator journey for the blind leak guard.

The guard is executed as a real subprocess against a repository containing a
leak. The assertion is on the process exit code and its output, not on a
mocked report: the run must abort (non-zero) and the operator must see the
offending file and line while the blocked value itself is never printed.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

GUARD = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "entity_leak_guard.py",
)

BLOCKED_VALUE = "e2e-blocked-entity"


def _sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@pytest.fixture()
def repo_with_leak(tmp_path):
    root = tmp_path / "repo"
    (root / "src").mkdir(parents=True)
    (root / "src" / "Clean.java").write_text(
        "class Clean {}\n", encoding="utf-8"
    )
    (root / "src" / "Leaky.java").write_text(
        "class Leaky {\n    String v = \"%s\";\n}\n" % BLOCKED_VALUE,
        encoding="utf-8",
    )
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_sha256_hex(BLOCKED_VALUE)]}),
        encoding="utf-8",
    )
    return root, registry


def _run(root, registry, *extra):
    return subprocess.run(
        [
            sys.executable,
            GUARD,
            "--root",
            str(root),
            "--registry",
            str(registry),
            *extra,
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_e2e_run_aborts_before_commit_on_leak(repo_with_leak):
    root, registry = repo_with_leak
    result = _run(root, registry)

    # Non-zero exit is the abort signal a pre-commit hook consumes.
    assert result.returncode == 1, result.stderr


def test_e2e_operator_sees_offending_file_and_line(repo_with_leak):
    root, registry = repo_with_leak
    result = _run(root, registry)

    assert "Leaky.java:2" in result.stdout
    assert "LEAK " in result.stdout


def test_e2e_blocked_value_is_never_printed(repo_with_leak):
    root, registry = repo_with_leak
    result = _run(root, registry)

    assert BLOCKED_VALUE not in result.stdout
    assert BLOCKED_VALUE not in result.stderr


def test_e2e_json_mode_is_machine_readable_and_blind(repo_with_leak):
    root, registry = repo_with_leak
    result = _run(root, registry, "--json")

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"][0]["line"] == 2
    assert BLOCKED_VALUE not in result.stdout


def test_e2e_clean_repository_passes(tmp_path):
    root = tmp_path / "clean"
    (root / "src").mkdir(parents=True)
    (root / "src" / "Clean.java").write_text(
        "class Clean {}\n", encoding="utf-8"
    )
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_sha256_hex(BLOCKED_VALUE)]}),
        encoding="utf-8",
    )

    result = _run(root, registry)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "result: CLEAN" in result.stdout


def test_e2e_missing_registry_is_a_configuration_error(tmp_path):
    root = tmp_path / "repo"
    root.mkdir()
    result = _run(root, tmp_path / "absent.json")

    assert result.returncode == 2
    assert "registry" in result.stderr.lower()
