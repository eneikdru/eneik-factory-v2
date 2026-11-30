"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Role: BARCAN-TAG-06 (QA Automation).

These tests deliberately try to falsify the zero-leak guarantee rather than
confirm it: each test names the concrete input that would break the guard if
the implementation regressed. All inputs are fixed (no randomness, no clock),
so every outcome is reproducible.
"""

import hashlib
import importlib.util
import os
import sys

import pytest


GUARD_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")


@pytest.fixture(scope="module")
 def guard_module():
    """Import entity_leak_guard.py by path so the test does not depend on cwd."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_matches_expected_sha256(guard_module):
    """A token hashed with the configured salt must equal the salted SHA-256."""
    salt = "fixed-test-salt"
    token = "ENT-042"
    expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()

    actual = guard_module.salted_digest(token, salt)

    assert actual == expected
    assert len(actual) == 64


def test_salted_digest_is_salt_sensitive(guard_module):
    """The same token under two salts must not collide (falsifies a salt-less impl)."""
    token = "ENT-042"

    first = guard_module.salted_digest(token, "salt-a")
    second = guard_module.salted_digest(token, "salt-b")

    assert first != second


def test_salted_digest_is_token_sensitive(guard_module):
    """Two distinct tokens under one salt must not collide."""
    salt = "fixed-test-salt"

    first = guard_module.salted_digest("ENT-001", salt)
    second = guard_module.salted_digest("ENT-002", salt)

    assert first != second


def test_digest_comparison_uses_constant_time_equality(guard_module):
    """Comparison helper must return True for equal digests and False otherwise."""
    salt = "fixed-test-salt"
    digest = guard_module.salted_digest("ENT-007", salt)

    assert guard_module.digests_equal(digest, digest) is True
    assert guard_module.digests_equal(digest, digest[:-1] + "0") is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard_module):
    """Blank lines and comments must be ignored, not treated as hashes."""
    raw = "\n# a comment\n\n" + ("a" * 64) + "\n   \n"

    parsed = guard_module.parse_blocked_hashes(raw)

    assert parsed == {"a" * 64}


def test_parse_blocked_hashes_rejects_short_line(guard_module):
    """A line that is not a 64-char hex digest must raise, not be silently dropped."""
    raw = "deadbeef\n"

    with pytest.raises(ValueError):
        guard_module.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_rejects_non_hex_line(guard_module):
    """A 64-char line with non-hex characters must raise."""
    raw = ("z" * 64) + "\n"

    with pytest.raises(ValueError):
        guard_module.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_normalises_case(guard_module):
    """Upper-case hex must normalise to lower-case so comparison is stable."""
    raw = ("A" * 64) + "\n"

    parsed = guard_module.parse_blocked_hashes(raw)

    assert parsed == {"a" * 64}


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_scan_is_zero(guard_module):
    """No findings must map to exit code 0."""
    assert guard_module.exit_code_for_findings([]) == 0


def test_exit_code_leak_found_is_nonzero(guard_module):
    """At least one finding must map to a non-zero exit code."""
    findings = [{"path": "src/Example.java", "line": 12}]

    assert guard_module.exit_code_for_findings(findings) != 0


def test_exit_code_is_stable_for_multiple_findings(guard_module):
    """Multiple findings must not change the mapped code (no accidental sum)."""
    one = guard_module.exit_code_for_findings([{"path": "a", "line": 1}])
    many = guard_module.exit_code_for_findings(
        [{"path": "a", "line": 1}, {"path": "b", "line": 2}]
    )

    assert one == many


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_injected_blocked_token_is_detected(guard_module):
    """Falsification: a blocked token injected into a line must be reported.

    This is the case that proves the guard is reachable from its own defect:
    the token is present in the scanned text, so a scan that returns no
    findings here is a false green.
    """
    salt = "fixed-test-salt"
    token = "ENT-042"
    blocked = {guard_module.salted_digest(token, salt)}
    text = "public class Example { /* " + token + " */ }"

    findings = guard_module.scan_text(
        path="src/Example.java",
        text=text,
        blocked_hashes=blocked,
        salt=salt,
    )

    assert len(findings) == 1
    assert findings[0]["path"] == "src/Example.java"
    assert findings[0]["line"] == 1


def test_injected_token_is_not_printed_in_findings(guard_module):
    """The finding must identify file and line but never echo the blocked value."""
    salt = "fixed-test-salt"
    token = "ENT-042"
    blocked = {guard_module.salted_digest(token, salt)}
    text = "line one\n" + token + "\nline three\n"

    findings = guard_module.scan_text(
        path="src/Example.java",
        text=text,
        blocked_hashes=blocked,
        salt=salt,
    )

    assert findings[0]["line"] == 2
    rendered = repr(findings)
    assert token not in rendered


def test_clean_text_produces_no_findings(guard_module):
    """Control case: text without any blocked token must yield zero findings."""
    salt = "fixed-test-salt"
    blocked = {guard_module.salted_digest("ENT-042", salt)}
    text = "public class Example { /* ENT-001 */ }"

    findings = guard_module.scan_text(
        path="src/Example.java",
        text=text,
        blocked_hashes=blocked,
        salt=salt,
    )

    assert findings == []
