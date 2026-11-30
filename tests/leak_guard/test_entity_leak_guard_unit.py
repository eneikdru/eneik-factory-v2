"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

Covers Acceptance Criteria 1:
  - salted digest comparison
  - malformed-line handling
  - exit-code mapping
  - the injected-token falsification case

All inputs are fixed constants; no wall clock, no randomness, no network.
"""

from __future__ import annotations

import hashlib
import importlib.util
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    """Import scripts/entity_leak_guard.py as a module without executing main()."""
    assert GUARD_PATH.is_file(), f"guard script missing at {GUARD_PATH}"
    spec = importlib.util.spec_from_file_location("entity_leak_guard_under_test", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic_for_fixed_salt(guard):
    token = "ENT-001"
    salt = "fixed-test-salt"
    first = guard.salted_digest(token, salt)
    second = guard.salted_digest(token, salt)
    assert first == second
    assert first == hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def test_salted_digest_differs_for_different_salt(guard):
    token = "ENT-001"
    assert guard.salted_digest(token, "salt-a") != guard.salted_digest(token, "salt-b")


def test_salted_digest_differs_for_different_token(guard):
    salt = "fixed-test-salt"
    assert guard.salted_digest("ENT-001", salt) != guard.salted_digest("ENT-002", salt)


def test_digest_match_accepts_known_blocked_hash(guard):
    token = "ENT-042"
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest(token, salt)}
    assert guard.is_blocked(token, blocked, salt) is True


def test_digest_match_rejects_unrelated_token(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    assert guard.is_blocked("ENT-043", blocked, salt) is False


def test_digest_match_is_case_sensitive(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    assert guard.is_blocked("ent-042", blocked, salt) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    raw = "\n# comment\n  \n" + "a" * 64 + "\n"
    parsed = guard.parse_blocked_hashes(raw)
    assert parsed == {"a" * 64}


def test_parse_blocked_hashes_rejects_non_hex_digest(guard):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes("zzzz" + "a" * 60 + "\n")


def test_parse_blocked_hashes_rejects_wrong_length_digest(guard):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes("abc123\n")


def test_parse_blocked_hashes_rejects_uppercase_hex(guard):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes("A" * 64 + "\n")


def test_parse_blocked_hashes_accepts_empty_document(guard):
    assert guard.parse_blocked_hashes("") == set()


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_scan_is_zero(guard):
    assert guard.exit_code_for(guard.ScanOutcome.CLEAN) == 0


def test_exit_code_leak_found_is_nonzero(guard):
    assert guard.exit_code_for(guard.ScanOutcome.LEAK_FOUND) != 0


def test_exit_code_malformed_input_is_nonzero_and_distinct(guard):
    leak_code = guard.exit_code_for(guard.ScanOutcome.LEAK_FOUND)
    malformed_code = guard.exit_code_for(guard.ScanOutcome.MALFORMED_INPUT)
    assert malformed_code != 0
    assert malformed_code != leak_code


def test_exit_code_io_error_is_nonzero_and_distinct(guard):
    codes = {
        guard.exit_code_for(guard.ScanOutcome.CLEAN),
        guard.exit_code_for(guard.ScanOutcome.LEAK_FOUND),
        guard.exit_code_for(guard.ScanOutcome.MALFORMED_INPUT),
        guard.exit_code_for(guard.ScanOutcome.IO_ERROR),
    }
    assert len(codes) == 4


# ---------------------------------------------------------------------------
# Injected-token falsification (Popper D008: actively try to break the guard)
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard):
    """Falsification: a token injected into otherwise clean text must be caught."""
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-007", salt)}
    clean_text = "line one\nline two\n"
    injected_text = clean_text + "prefix ENT-007 suffix\n"

    assert guard.scan_text(clean_text, blocked, salt).outcome is guard.ScanOutcome.CLEAN
    result = guard.scan_text(injected_text, blocked, salt)
    assert result.outcome is guard.ScanOutcome.LEAK_FOUND
    assert result.line_number == 3


def test_injected_token_report_does_not_echo_blocked_value(guard):
    """The finding must name file/line but never print the blocked value itself."""
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-007", salt)}
    result = guard.scan_text("ENT-007\n", blocked, salt)
    rendered = guard.render_finding("fixture.txt", result)
    assert "fixture.txt" in rendered
    assert "1" in rendered
    assert "ENT-007" not in rendered


def test_injected_token_split_across_lines_is_not_a_false_positive(guard):
    """A token broken by a newline is not the token; guard must not over-match."""
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-007", salt)}
    result = guard.scan_text("ENT-\n007\n", blocked, salt)
    assert result.outcome is guard.ScanOutcome.CLEAN
