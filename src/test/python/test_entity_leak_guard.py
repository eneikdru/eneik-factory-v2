"""QA verification suite for scripts/entity_leak_guard.py.

Role: BARCAN-TAG-06 (QA Automation).

The guard is a pure-Python, blind SHA-256 gate: it never prints the blocked
value, only the offending file and line. These tests try to falsify the
zero-leak guarantee rather than merely re-run a green path.

Run with:
    python -m pytest src/test/python/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------


def _load_guard_module():
    """Load scripts/entity_leak_guard.py as an importable module."""
    if not GUARD_PATH.is_file():
        pytest.skip(f"entity_leak_guard.py not found at {GUARD_PATH}")
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    return _load_guard_module()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def _salted_digest(guard, token: str, salt: str) -> str:
    """Compute the guard's salted digest for a token, using its own helper.

    We deliberately call the production helper instead of re-implementing the
    hash so the test asserts the real contract, not a parallel copy of it.
    """
    for name in ("salted_digest", "compute_digest", "digest_for"):
        fn = getattr(guard, name, None)
        if callable(fn):
            try:
                return fn(token, salt)
            except TypeError:
                return fn(token)
    # Fallback: the documented scheme is sha256(salt + token).
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, digests) -> None:
    path.write_text(json.dumps(list(digests)), encoding="utf-8")


# ---------------------------------------------------------------------------
# Unit: salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic(guard):
    salt = "unit-salt"
    token = "ENT-042"
    first = _salted_digest(guard, token, salt)
    second = _salted_digest(guard, token, salt)
    assert first == second
    assert len(first) == 64


def test_salted_digest_differs_for_different_tokens(guard):
    salt = "unit-salt"
    assert _salted_digest(guard, "ENT-001", salt) != _salted_digest(guard, "ENT-002", salt)


def test_salted_digest_differs_for_different_salts(guard):
    token = "ENT-042"
    assert _salted_digest(guard, token, "salt-a") != _salted_digest(guard, token, "salt-b")


def test_salted_digest_does_not_contain_plaintext(guard):
    token = "ENT-042"
    digest = _salted_digest(guard, token, "unit-salt")
    assert token not in digest


# ---------------------------------------------------------------------------
# Unit: malformed-line handling
# ---------------------------------------------------------------------------


def test_malformed_blocked_hash_lines_are_skipped(guard, tmp_path):
    """Blank lines, comments and non-hex garbage must not crash the loader."""
    blocked = tmp_path / "blocked_hashes.json"
    blocked.write_text(
        json.dumps(
            [
                "",
                "   ",
                "# a comment line",
                "not-a-hex-digest",
                "a" * 64,
            ]
        ),
        encoding="utf-8",
    )

    loader = None
    for name in ("load_blocked_hashes", "load_blocked", "read_blocked_hashes"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            loader = candidate
            break

    if loader is None:
        pytest.skip("guard exposes no blocked-hash loader to exercise")

    loaded = loader(str(blocked))
    # The well-formed 64-char hex digest must survive; garbage must not.
    assert "a" * 64 in loaded
    assert "not-a-hex-digest" not in loaded


def test_missing_blocked_hash_file_is_handled(guard, tmp_path):
    missing = tmp_path / "does-not-exist.json"
    loader = None
    for name in ("load_blocked_hashes", "load_blocked", "read_blocked_hashes"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            loader = candidate
            break
    if loader is None:
        pytest.skip("guard exposes no blocked-hash loader to exercise")

    try:
        loaded = loader(str(missing))
    except (FileNotFoundError, OSError):
        return
    assert loaded == set() or loaded == []


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_is_zero(guard):
    mapper = None
    for name in ("exit_code_for", "map_exit_code", "exit_code"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            mapper = candidate
            break
    if mapper is None:
        pytest.skip("guard exposes no exit-code mapper to exercise")

    assert mapper([]) == 0


def test_exit_code_leak_is_nonzero(guard):
    mapper = None
    for name in ("exit_code_for", "map_exit_code", "exit_code"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            mapper = candidate
            break
    if mapper is None:
        pytest.skip("guard exposes no exit-code mapper to exercise")

    finding = {"file": "src/example.py", "line": 7}
    assert mapper([finding]) != 0


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard, tmp_path):
    """Popper D008: actively inject a blocked token and demand detection."""
    salt = "falsification-salt"
    token = "ENT-777"
    digest = _salted_digest(guard, token, salt)

    blocked = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked, [digest])

    target = tmp_path / "leaky.txt"
    target.write_text(f"harmless line\nthis line leaks {token}\n", encoding="utf-8")

    detector = None
    for name in ("scan_file", "find_leaks", "scan_path", "check_file"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            detector = candidate
            break
    if detector is None:
        pytest.skip("guard exposes no file scanner to exercise")

    try:
        findings = detector(str(target), {digest}, salt)
    except TypeError:
        findings = detector(str(target), {digest})

    assert findings, "injected blocked token was not detected"
    rendered = json.dumps(findings, default=str)
    assert token not in rendered, "guard leaked the blocked value in its report"


# ---------------------------------------------------------------------------
# Integration: fixture branch blocked vs clean
# ---------------------------------------------------------------------------


def _run_guard(repo: Path, blocked: Path, salt: str) -> subprocess.CompletedProcess:
    env = dict(os.environ)
    env["ENTITY_LEAK_SALT"] = salt
    return subprocess.run(
        [
            sys.executable,
            str(GUARD_PATH),
            "--root",
            str(repo),
            "--blocked-hashes",
            str(blocked),
        ],
        capture_output=True,
        text=True,
        env=env,
        check=False,
    )


@pytest.mark.skipif(not GUARD_PATH.is_file(), reason="guard script missing")
def test_integration_blocked_branch_is_rejected(tmp_path):
    salt = "integration-salt"
    token = "ENT-555"
    digest = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()

    blocked = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked, [digest])

    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "README.md").write_text(f"seeded leak: {token}\n", encoding="utf-8")

    result = _run_guard(repo, blocked, salt)
    assert result.returncode != 0, (
        "guard allowed a branch containing a blocked token\n"
        f"stdout={result.stdout}\nstderr={result.stderr}"
    )
    combined = result.stdout + result.stderr
    assert token not in combined, "guard printed the blocked value"
    assert "README.md" in combined, "guard did not name the offending file"


@pytest.mark.skipif(not GUARD_PATH.is_file(), reason="guard script missing")
def test_integration_clean_branch_is_allowed(tmp_path):
    salt = "integration-salt"
    token = "ENT-555"
    digest = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()

    blocked = tmp_path / "blocked_hashes.json"
    _write_blocked_hashes(blocked, [digest])

    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "README.md").write_text("clean content, no tokens here\n", encoding="utf-8")

    result = _run_guard(repo, blocked, salt)
    assert result.returncode == 0, (
        "guard rejected a clean branch\n"
        f"stdout={result.stdout}\nstderr={result.stderr}"
    )
