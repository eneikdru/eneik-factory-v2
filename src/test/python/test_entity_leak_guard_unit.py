"""Unit tests for the pure hashing/matching logic of the entity leak guard.

BARCAN-TAG-06: these tests are falsification attempts, not confirmations.
They target the pure functions only (no filesystem, no git, no network) so a
failure unambiguously points at the matching logic rather than at plumbing.

Determinism: every digest is computed from a fixed salt and a fixed token;
no wall-clock, no RNG, no generated id feeds any asserted value.
"""

import hashlib
import importlib.util
import pathlib
import sys

import pytest


GUARD_PATH = pathlib.Path(__file__).resolve().parents[3] / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    """Load scripts/entity_leak_guard.py as a module without requiring a package."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "unit-test-salt-0001"
FIXED_TOKEN = "ENT-042"


def _digest(token: str, salt: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_matches_expected_token(guard):
    expected = _digest(FIXED_TOKEN, FIXED_SALT)
    assert guard.salted_digest(FIXED_TOKEN, FIXED_SALT) == expected


def test_salted_digest_is_salt_dependent(guard):
    """Same token under a different salt must not collide."""
    a = guard.salted_digest(FIXED_TOKEN, FIXED_SALT)
    b = guard.salted_digest(FIXED_TOKEN, FIXED_SALT + "-other")
    assert a != b


def test_salted_digest_is_token_dependent(guard):
    a = guard.salted_digest(FIXED_TOKEN, FIXED_SALT)
    b = guard.salted_digest("ENT-043", FIXED_SALT)
    assert a != b


def test_digest_comparison_uses_constant_time_equality(guard):
    """The comparison helper must accept equal digests and reject unequal ones."""
    expected = _digest(FIXED_TOKEN, FIXED_SALT)
    assert guard.digests_equal(expected, expected) is True
    assert guard.digests_equal(expected, _digest("ENT-999", FIXED_SALT)) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    raw = "\n# a comment\n" + _digest(FIXED_TOKEN, FIXED_SALT) + "\n\n"
    parsed = guard.parse_blocked_hashes(raw)
    assert parsed == [_digest(FIXED_TOKEN, FIXED_SALT)]


def test_parse_blocked_hashes_rejects_non_hex_line(guard):
    raw = "not-a-sha256-digest\n"
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_rejects_wrong_length_digest(guard):
    raw = "abc123\n"
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_reports_offending_line_number(guard):
    raw = _digest(FIXED_TOKEN, FIXED_SALT) + "\nzzz\n"
    with pytest.raises(guard.MalformedBlockedHashError) as excinfo:
        guard.parse_blocked_hashes(raw)
    assert excinfo.value.line_number == 2


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_when_no_match(guard):
    assert guard.exit_code_for(matches=[]) == guard.EXIT_CLEAN


def test_exit_code_leak_when_match_present(guard):
    assert guard.exit_code_for(matches=[("a.txt", 3)]) == guard.EXIT_LEAK


def test_exit_code_error_when_malformed(guard):
    assert guard.exit_code_for(error=guard.MalformedBlockedHashError(1)) == guard.EXIT_ERROR


def test_exit_codes_are_distinct(guard):
    assert len({guard.EXIT_CLEAN, guard.EXIT_LEAK, guard.EXIT_ERROR}) == 3


# ---------------------------------------------------------------------------
# Injected-token falsification case (Popper: actively try to break it)
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard):
    """A token injected into a scanned line must be caught by the matcher."""
    blocked = {_digest(FIXED_TOKEN, FIXED_SALT)}
    line = "const entity = \"" + FIXED_TOKEN + "\";"
    assert guard.line_matches_blocked(line, blocked, FIXED_SALT) is True


def test_injected_token_inside_longer_identifier_is_detected(guard):
    """Substring injection must not evade the matcher."""
    blocked = {_digest(FIXED_TOKEN, FIXED_SALT)}
    line = "prefix_" + FIXED_TOKEN + "_suffix"
    assert guard.line_matches_blocked(line, blocked, FIXED_SALT) is True


def test_clean_line_does_not_match(guard):
    blocked = {_digest(FIXED_TOKEN, FIXED_SALT)}
    assert guard.line_matches_blocked("const entity = \"ENT-999\";", blocked, FIXED_SALT) is False


def test_match_does_not_leak_blocked_value_in_result(guard):
    """The match record must carry file/line only, never the blocked value."""
    blocked = {_digest(FIXED_TOKEN, FIXED_SALT)}
    line = "const entity = \"" + FIXED_TOKEN + "\";"
    record = guard.describe_match("src/app.js", 7, line, blocked, FIXED_SALT)
    assert record.file == "src/app.js"
    assert record.line == 7
    assert FIXED_TOKEN not in repr(record)
