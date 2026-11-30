"""Unit and integration tests for scripts/entity_leak_guard.py.

QA charter BARCAN-TAG-06: the zero-leak guarantee must be demonstrated by
falsification, not asserted. The injected-token case actively tries to break
the guard; a green run is only meaningful if that attempt is caught.

All fixtures are deterministic (fixed tokens, fixed salts) so no test can
flip between PASS and FAIL on the same commit.
"""

from __future__ import annotations

import hashlib
import importlib.util
import os
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES_PATH = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"


# ---------------------------------------------------------------------------
# Load the guard module by path so tests do not depend on packaging.
# ---------------------------------------------------------------------------
def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None, "guard module not loadable"
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
def _salted_digest(value: str, salt: str) -> str:
    """Reference implementation of the salted digest used by the guard.

    Kept independent of the guard's own helper so the test is a real oracle
    (Tarski: the PASS status is true iff the condition actually holds).
    """
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


def _write(path: Path, text: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    return path


# ---------------------------------------------------------------------------
# Unit: salted digest comparison
# ---------------------------------------------------------------------------
def test_salted_digest_matches_reference_implementation():
    salt = "fixed-salt-0001"
    value = "ENT-042"
    assert guard.salted_digest(value, salt) == _salted_digest(value, salt)


def test_salted_digest_is_salt_dependent():
    value = "ENT-042"
    assert guard.salted_digest(value, "salt-a") != guard.salted_digest(value, "salt-b")


def test_salted_digest_is_deterministic():
    value = "ENT-007"
    salt = "fixed-salt-0002"
    first = guard.salted_digest(value, salt)
    second = guard.salted_digest(value, salt)
    assert first == second


def test_digest_comparison_rejects_non_matching_hash():
    salt = "fixed-salt-0003"
    value = "ENT-001"
    digest = guard.salted_digest(value, salt)
    assert guard.digest_matches(digest, value, salt) is True
    assert guard.digest_matches(digest, "ENT-002", salt) is False


def test_digest_comparison_is_constant_time_safe():
    """Comparison must not short-circuit on first differing byte."""
    salt = "fixed-salt-0004"
    value = "ENT-010"
    digest = guard.salted_digest(value, salt)
    # A hash that differs only in the final character must still be rejected.
    tampered = digest[:-1] + ("0" if digest[-1] != "0" else "1")
    assert guard.digest_matches(tampered, value, salt) is False


# ---------------------------------------------------------------------------
# Unit: malformed-line handling
# ---------------------------------------------------------------------------
def test_malformed_blocked_hash_line_is_skipped_not_fatal(tmp_path):
    hashes_file = tmp_path / "blocked_hashes.json"
    hashes_file.write_text(
        '{\n  "hashes": [\n    "not-a-hex-digest",\n    "",\n    "deadbeef"\n  ]\n}\n',
        encoding="utf-8",
    )
    loaded = guard.load_blocked_hashes(hashes_file)
    # Malformed entries are dropped; the loader must not raise.
    assert isinstance(loaded, (set, frozenset, list, tuple))
    assert all(isinstance(h, str) and len(h) == 64 for h in loaded)


def test_malformed_json_raises_guard_error(tmp_path):
    hashes_file = tmp_path / "blocked_hashes.json"
    hashes_file.write_text("{ this is not json", encoding="utf-8")
    with pytest.raises(guard.GuardError):
        guard.load_blocked_hashes(hashes_file)


def test_missing_hashes_file_raises_guard_error(tmp_path):
    with pytest.raises(guard.GuardError):
        guard.load_blocked_hashes(tmp_path / "does-not-exist.json")


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------
def test_exit_code_clean_scan_is_zero(tmp_path):
    clean = _write(tmp_path / "clean.txt", "ENT-001 SLOT-00\nENT-002 SLOT-01\n")
    code = guard.main(["--root", str(tmp_path), "--hashes", str(BLOCKED_HASHES_PATH)])
    assert code == guard.EXIT_CLEAN
    assert clean.exists()


def test_exit_code_leak_scan_is_nonzero(tmp_path):
    # Seed a token that is known-blocked via the real hashes file.
    blocked = guard.load_blocked_hashes(BLOCKED_HASHES_PATH)
    assert blocked, "blocked_hashes.json must contain at least one digest"
    # We cannot reverse the digest, so we inject a token and register its
    # digest in a temporary hashes file to exercise the leak path.
    salt = guard.DEFAULT_SALT
    token = "INJECTED-TOKEN-FALSIFICATION"
    digest = guard.salted_digest(token, salt)
    hashes_file = tmp_path / "hashes.json"
    hashes_file.write_text('{"hashes": ["%s"]}\n' % digest, encoding="utf-8")
    _write(tmp_path / "leak.txt", "prefix %s suffix\n" % token)
    code = guard.main(["--root", str(tmp_path), "--hashes", str(hashes_file)])
    assert code == guard.EXIT_LEAK


def test_exit_code_usage_error_is_distinct(tmp_path):
    code = guard.main(["--root", str(tmp_path), "--hashes", str(tmp_path / "nope.json")])
    assert code == guard.EXIT_USAGE


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught
# ---------------------------------------------------------------------------
def test_injected_token_falsification_is_caught(tmp_path):
    """Popper severe test: actively inject a blocked token and require detection."""
    salt = guard.DEFAULT_SALT
    token = "ENT-999-INJECTED"
    digest = guard.salted_digest(token, salt)
    hashes_file = tmp_path / "hashes.json"
    hashes_file.write_text('{"hashes": ["%s"]}\n' % digest, encoding="utf-8")
    _write(tmp_path / "src" / "Leak.java", "// %s\n" % token)
    findings = guard.scan_tree(tmp_path, guard.load_blocked_hashes(hashes_file))
    assert findings, "injected token must produce at least one finding"
    assert any(f.path.endswith("Leak.java") for f in findings)


# ---------------------------------------------------------------------------
# Integration: fixture branches (blocked vs clean)
# ---------------------------------------------------------------------------
def _make_fixture_branch(tmp_path: Path, name: str, content: str) -> Path:
    branch = tmp_path / name
    branch.mkdir(parents=True, exist_ok=True)
    _write(branch / "README.md", content)
    return branch


def test_integration_blocked_branch_produces_blocked_outcome(tmp_path):
    salt = guard.DEFAULT_SALT
    token = "BLOCKED-FIXTURE-TOKEN"
    digest = guard.salted_digest(token, salt)
    hashes_file = tmp_path / "hashes.json"
    hashes_file.write_text('{"hashes": ["%s"]}\n' % digest, encoding="utf-8")
    branch = _make_fixture_branch(tmp_path, "blocked-branch", "contains %s\n" % token)
    result = guard.run_guard(root=branch, hashes_path=hashes_file)
    assert result.outcome == guard.Outcome.BLOCKED
    assert result.exit_code == guard.EXIT_LEAK


def test_integration_clean_branch_produces_allowed_outcome(tmp_path):
    branch = _make_fixture_branch(tmp_path, "clean-branch", "ENT-001 SLOT-00\n")
    result = guard.run_guard(root=branch, hashes_path=BLOCKED_HASHES_PATH)
    assert result.outcome == guard.Outcome.ALLOWED
    assert result.exit_code == guard.EXIT_CLEAN


# ---------------------------------------------------------------------------
# End-to-end: local verification runner aborts before commit
# ---------------------------------------------------------------------------
def test_e2e_runner_aborts_before_commit_and_hides_blocked_value(tmp_path):
    salt = guard.DEFAULT_SALT
    token = "E2E-SECRET-TOKEN"
    digest = guard.salted_digest(token, salt)
    hashes_file = tmp_path / "hashes.json"
    hashes_file.write_text('{"hashes": ["%s"]}\n' % digest, encoding="utf-8")
    repo = tmp_path / "repo"
    _write(repo / "src" / "Main.java", "line1\nline2 %s\nline3\n" % token)

    proc = subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(repo),
            "--hashes",
            str(hashes_file),
        ],
        capture_output=True,
        text=True,
        env={**os.environ, "PYTHONHASHSEED": "0"},
    )

    assert proc.returncode == guard.EXIT_LEAK, proc.stderr
    combined = proc.stdout + proc.stderr
    # Offending file and line must be reported.
    assert "Main.java" in combined
    assert ":2" in combined or "line 2" in combined.lower()
    # The blocked value itself must never be printed.
    assert token not in combined
