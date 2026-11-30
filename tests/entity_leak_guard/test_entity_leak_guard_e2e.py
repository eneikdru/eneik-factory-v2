"""End-to-end test of the operator journey.

Covers Acceptance Criterion 3: running the local verification runner on a
repository containing a leak aborts before commit, and the operator sees the
offending file and line without the blocked value being printed.

The guard is executed as a real subprocess (not imported), so the assertion is
about the actual process exit code and the actual bytes on stdout/stderr.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest


REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

E2E_TOKEN = "zz-e2e-blocked-token-zz"


def _digest(value):
    import hashlib
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _run_guard(root, registry, extra=None):
    command = [
        sys.executable, GUARD,
        "--root", str(root),
        "--registry", str(registry),
    ]
    if extra:
        command.extend(extra)
    return subprocess.run(command, capture_output=True, text=True, timeout=120)


def _write_registry(tmp_path, digests):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": digests}), encoding="utf-8")
    return path


def test_e2e_leak_aborts_the_run(tmp_path):
    registry = _write_registry(tmp_path, [_digest(E2E_TOKEN)])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "src").mkdir()
    (repo / "src" / "Leaky.java").write_text(
        "class Leaky {\n    String s = \"%s\";\n}\n" % E2E_TOKEN,
        encoding="utf-8",
    )

    result = _run_guard(repo, registry)

    assert result.returncode == 1, result.stderr
    assert "LEAK" in result.stdout
    assert "Leaky.java" in result.stdout
    assert ":2" in result.stdout


def test_e2e_leak_does_not_print_the_blocked_value(tmp_path):
    registry = _write_registry(tmp_path, [_digest(E2E_TOKEN)])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "leak.txt").write_text(E2E_TOKEN, encoding="utf-8")

    result = _run_guard(repo, registry)

    assert result.returncode == 1
    assert E2E_TOKEN not in result.stdout
    assert E2E_TOKEN not in result.stderr


def test_e2e_clean_repo_passes(tmp_path):
    registry = _write_registry(tmp_path, [_digest(E2E_TOKEN)])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "clean.txt").write_text("nothing blocked here\n", encoding="utf-8")

    result = _run_guard(repo, registry)

    assert result.returncode == 0, result.stderr
    assert "result: CLEAN" in result.stdout


def test_e2e_missing_registry_is_a_config_error(tmp_path):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "clean.txt").write_text("ok\n", encoding="utf-8")

    result = _run_guard(repo, tmp_path / "absent.json")

    assert result.returncode == 2
    assert "registry" in result.stderr.lower()


def test_e2e_plaintext_registry_is_a_config_error(tmp_path):
    registry = _write_registry(tmp_path, ["Some Real Name"])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "clean.txt").write_text("ok\n", encoding="utf-8")

    result = _run_guard(repo, registry)

    assert result.returncode == 2
    assert "Some Real Name" not in result.stdout
    assert "Some Real Name" not in result.stderr


def test_e2e_json_report_is_machine_readable(tmp_path):
    registry = _write_registry(tmp_path, [_digest(E2E_TOKEN)])
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "leak.txt").write_text(E2E_TOKEN, encoding="utf-8")

    result = _run_guard(repo, registry, extra=["--json"])

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"][0]["path"].endswith("leak.txt")
    assert E2E_TOKEN not in result.stdout
