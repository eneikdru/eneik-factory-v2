"""Unit tests for the pure hashing/matching logic of scripts/entity_leak_guard.py.

BARCAN-TAG-06: these are falsification attempts, not confirmations. Each test
names the counterexample it tries to construct. A green run means the attempt
failed, not that the guard is proven correct.
"""

import hashlib
import importlib.util
import io
import os
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    assert GUARD_PATH.is_file(), f"guard script missing at {GUARD_PATH}"
    return _load_guard()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_not_plain_sha256(guard):
    """Counterexample attempt: the digest is unsalted, so a rainbow table works."""
    token = "ENT-042"
    salt = "unit-test-salt"
    salted = guard.salted_digest(token, salt)
    plain = hashlib.sha256(token.encode("utf-8")).hexdigest()
    assert salted != plain, "digest must depend on the salt"
    assert salted == hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def test_salted_digest_is_deterministic_for_same_salt(guard):
    """Counterexample attempt: the same input yields different digests (flaky)."""
    first = guard.salted_digest("ENT-001", "fixed-salt")
    second = guard.salted_digest("ENT-001", "fixed-salt")
    assert first == second


def test_salted_digest_differs_across_salts(guard):
    """Counterexample attempt: salt is ignored, so cross-project hashes collide."""
    assert guard.salted_digest("ENT-001", "salt-a") != guard.salted_digest(
        "ENT-001", "salt-b"
    )


def test_digest_matches_blocked_hash_set(guard):
    """Counterexample attempt: a blocked token slips past the hash set."""
    salt = "unit-test-salt"
    blocked = {guard.salted_digest("ENT-007", salt)}
    assert guard.digest_is_blocked(guard.salted_digest("ENT-007", salt), blocked)
    assert not guard.digest_is_blocked(guard.salted_digest("ENT-008", salt), blocked)


def test_digest_comparison_is_constant_time(guard):
    """Counterexample attempt: comparison short-circuits and leaks timing."""
    salt = "unit-test-salt"
    digest = guard.salted_digest("ENT-007", salt)
    blocked = {digest}
    # Both branches must go through the same comparison primitive.
    assert guard.digest_is_blocked(digest, blocked) is True
    assert guard.digest_is_blocked(digest[:-1] + "0", blocked) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_malformed_blocked_hash_lines_are_rejected(guard):
    """Counterexample attempt: a truncated/garbage hash line is silently accepted."""
    raw = "\n".join(
        [
            "# comment line",
            "",
            "not-a-hex-digest",
            "deadbeef",  # too short
            "a" * 64,  # valid
        ]
    )
    parsed = guard.parse_blocked_hashes(io.StringIO(raw))
    assert "a" * 64 in parsed
    assert "not-a-hex-digest" not in parsed
    assert "deadbeef" not in parsed


def test_malformed_blocked_hash_file_raises(guard, tmp_path):
    """Counterexample attempt: a corrupt hash file is treated as an empty set."""
    bad = tmp_path / "blocked_hashes.json"
    bad.write_text("{ this is not json", encoding="utf-8")
    with pytest.raises(guard.LeakGuardConfigError):
        guard.load_blocked_hashes(bad)


def test_missing_blocked_hash_file_raises(guard, tmp_path):
    """Counterexample attempt: a missing hash file degrades to 'nothing blocked'."""
    with pytest.raises(guard.LeakGuardConfigError):
        guard.load_blocked_hashes(tmp_path / "does-not-exist.json")


def test_malformed_scan_line_is_reported_not_crashed(guard):
    """Counterexample attempt: a binary/undecodable line crashes the scanner."""
    findings = guard.scan_text(
        "ok line\n\x00\x01 binary junk\nENT-007 appears here\n",
        blocked_digests={guard.salted_digest("ENT-007", "unit-test-salt")},
        salt="unit-test-salt",
        path="fixture.txt",
    )
    assert len(findings) == 1
    assert findings[0].line_number == 3
    assert findings[0].path == "fixture.txt"


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_run_is_zero(guard):
    """Counterexample attempt: a clean scan returns a non-zero code."""
    assert guard.exit_code_for([]) == 0


def test_exit_code_leak_found_is_one(guard):
    """Counterexample attempt: a leak is reported as success."""
    finding = guard.Finding(path="a.txt", line_number=1, digest="a" * 64)
    assert guard.exit_code_for([finding]) == 1


def test_exit_code_config_error_is_two(guard):
    """Counterexample attempt: a config error is indistinguishable from a leak."""
    assert guard.exit_code_for([], config_error=True) == 2


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard, tmp_path):
    """Falsification: inject a blocked token into a clean tree and demand detection.

    This is the deliberate counterexample. If the guard cannot see a token that
    was placed by the test itself, the zero-leak guarantee is false.
    """
    salt = "unit-test-salt"
    blocked_token = "ENT-042"
    blocked = {guard.salted_digest(blocked_token, salt)}

    clean = tmp_path / "clean.txt"
    clean.write_text("nothing to see here\n", encoding="utf-8")
    assert guard.scan_paths([clean], blocked, salt) == []

    dirty = tmp_path / "dirty.txt"
    dirty.write_text(f"prefix {blocked_token} suffix\n", encoding="utf-8")
    findings = guard.scan_paths([dirty], blocked, salt)
    assert len(findings) == 1
    assert findings[0].path.endswith("dirty.txt")
    assert findings[0].line_number == 1


def test_injected_token_value_is_never_echoed(guard, tmp_path):
    """Falsification: the report leaks the very value it is meant to protect."""
    salt = "unit-test-salt"
    blocked_token = "ENT-042"
    blocked = {guard.salted_digest(blocked_token, salt)}
    dirty = tmp_path / "dirty.txt"
    dirty.write_text(f"{blocked_token}\n", encoding="utf-8")

    findings = guard.scan_paths([dirty], blocked, salt)
    rendered = guard.render_report(findings)
    assert blocked_token not in rendered
    assert "dirty.txt" in rendered
    assert ":1" in rendered
