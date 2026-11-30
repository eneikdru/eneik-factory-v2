"""Unit and integration coverage for scripts/entity_leak_guard.py.

Epistemic contract (BARCAN-TAG-06):
- Every assertion here corresponds to a real executed check (Tarski T-schema):
  a PASS means the guard's observable behaviour was actually exercised.
- The suite is written to falsify the guard (Popper): the injected-token case
  asserts the guard FAILS when a blocked value is present, so a guard that
  silently allows leaks cannot pass this suite.
- No assertion depends on wall-clock time or unseeded randomness.
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import os
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    """Import scripts/entity_leak_guard.py as a module without packaging it."""
    assert GUARD_PATH.is_file(), f"guard script missing at {GUARD_PATH}"
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def _sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, hashes) -> Path:
    path.write_text("\n".join(hashes) + "\n", encoding="utf-8")
    return path


# ---------------------------------------------------------------------------
# Pure hashing / matching logic
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic_for_same_salt(guard):
    """Same value + same salt must yield the same digest (reproducible)."""
    salt = "fixed-test-salt"
    first = guard.salted_digest("ENT-001", salt)
    second = guard.salted_digest("ENT-001", salt)
    assert first == second
    assert isinstance(first, str) and len(first) == 64


def test_salted_digest_differs_across_salts(guard):
    """Different salts must produce different digests for the same value."""
    a = guard.salted_digest("ENT-001", "salt-a")
    b = guard.salted_digest("ENT-001", "salt-b")
    assert a != b


def test_salted_digest_matches_plain_sha256_when_salt_empty(guard):
    """With an empty salt the digest must equal plain SHA-256 of the value."""
    assert guard.salted_digest("ENT-042", "") == _sha256_hex("ENT-042")


def test_matching_uses_digest_comparison_not_plaintext(guard, tmp_path):
    """A blocked hash must match its preimage and only its preimage."""
    salt = "unit-salt"
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest("ENT-007", salt)],
    )
    hashes = guard.load_blocked_hashes(blocked)
    assert guard.is_blocked("ENT-007", hashes, salt) is True
    assert guard.is_blocked("ENT-008", hashes, salt) is False


def test_matching_is_case_sensitive(guard, tmp_path):
    """Digest comparison must not be case-folded."""
    salt = "unit-salt"
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest("ENT-007", salt)],
    )
    hashes = guard.load_blocked_hashes(blocked)
    assert guard.is_blocked("ent-007", hashes, salt) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_skips_blank_and_comment_lines(guard, tmp_path):
    """Blank lines and comments must be ignored, not treated as hashes."""
    good = guard.salted_digest("ENT-001", "s")
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        "\n".join(["", "# comment", good, "   ", "# another"]) + "\n",
        encoding="utf-8",
    )
    hashes = guard.load_blocked_hashes(path)
    assert good in hashes
    assert "" not in hashes
    assert "# comment" not in hashes


def test_load_blocked_hashes_rejects_malformed_digest(guard, tmp_path):
    """A non-hex / wrong-length line must raise, not be silently accepted."""
    path = tmp_path / "blocked_hashes.json"
    path.write_text("not-a-sha256\n", encoding="utf-8")
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_missing_file_raises(guard, tmp_path):
    """A missing blocked-hashes file must raise a clear error."""
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(tmp_path / "does-not-exist.json")


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_scan_is_zero(guard, tmp_path):
    """No leak found -> exit code 0."""
    target = tmp_path / "clean.txt"
    target.write_text("ENT-001 ENT-002\n", encoding="utf-8")
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest("ENT-999", "s")],
    )
    code = guard.run_scan([target], blocked, salt="s", out=io.StringIO())
    assert code == guard.EXIT_CLEAN == 0


def test_exit_code_leak_found_is_nonzero(guard, tmp_path):
    """A leak found -> the documented leak exit code, never 0."""
    target = tmp_path / "leaky.txt"
    target.write_text("ENT-999\n", encoding="utf-8")
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest("ENT-999", "s")],
    )
    code = guard.run_scan([target], blocked, salt="s", out=io.StringIO())
    assert code == guard.EXIT_LEAK
    assert code != 0


def test_exit_code_config_error_is_distinct(guard, tmp_path):
    """A malformed config must map to its own exit code, not the leak code."""
    target = tmp_path / "clean.txt"
    target.write_text("ENT-001\n", encoding="utf-8")
    bad = tmp_path / "blocked_hashes.json"
    bad.write_text("garbage\n", encoding="utf-8")
    code = guard.run_scan([target], bad, salt="s", out=io.StringIO())
    assert code == guard.EXIT_CONFIG_ERROR
    assert code not in (guard.EXIT_CLEAN, guard.EXIT_LEAK)


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught, and must not be echoed
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_and_not_printed(guard, tmp_path):
    """Popper falsification case.

    Inject a blocked value into a file and assert:
      1. the guard reports a leak (exit code EXIT_LEAK), and
      2. the offending file and line are reported, and
      3. the blocked plaintext value itself is NEVER printed.
    """
    secret = "ENT-777"
    target = tmp_path / "injected.txt"
    target.write_text("line one\n" + secret + "\nline three\n", encoding="utf-8")
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest(secret, "s")],
    )

    out = io.StringIO()
    code = guard.run_scan([target], blocked, salt="s", out=out)
    report = out.getvalue()

    assert code == guard.EXIT_LEAK
    assert str(target) in report
    assert ":2" in report
    assert secret not in report


def test_clean_branch_produces_allowed_outcome(guard, tmp_path):
    """Integration-style: a clean tree yields the allowed (exit 0) outcome."""
    clean = tmp_path / "clean.txt"
    clean.write_text("ENT-001\nENT-002\n", encoding="utf-8")
    blocked = _write_blocked_hashes(
        tmp_path / "blocked_hashes.json",
        [guard.salted_digest("ENT-777", "s")],
    )
    out = io.StringIO()
    code = guard.run_scan([clean], blocked, salt="s", out=out)
    assert code == guard.EXIT_CLEAN
    assert "ENT-777" not in out.getvalue()
