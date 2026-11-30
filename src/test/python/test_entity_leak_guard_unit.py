"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Covers Acceptance Criterion 1:
  - salted digest comparison
  - malformed-line handling
  - exit-code mapping
  - injected-token falsification case

All digests are computed with a fixed salt supplied by the test, so the
outcome is reproducible (no unseeded randomness, no wall-clock input).
"""

import hashlib
import importlib.util
import os
import sys
import unittest

GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()

FIXED_SALT = "test-salt-0001"


def _digest(value, salt=FIXED_SALT):
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


class SaltedDigestComparisonTest(unittest.TestCase):
    """The guard must compare salted SHA-256 digests, never raw values."""

    def test_same_value_same_salt_matches(self):
        self.assertTrue(guard.digests_match(_digest("ENT-001"), _digest("ENT-001")))

    def test_different_value_same_salt_does_not_match(self):
        self.assertFalse(guard.digests_match(_digest("ENT-001"), _digest("ENT-002")))

    def test_same_value_different_salt_does_not_match(self):
        self.assertFalse(
            guard.digests_match(_digest("ENT-001", FIXED_SALT), _digest("ENT-001", "other-salt"))
        )

    def test_comparison_is_case_insensitive_on_hex(self):
        upper = _digest("ENT-001").upper()
        self.assertTrue(guard.digests_match(upper, _digest("ENT-001")))

    def test_empty_digest_never_matches(self):
        self.assertFalse(guard.digests_match("", _digest("ENT-001")))
        self.assertFalse(guard.digests_match(_digest("ENT-001"), ""))


class MalformedLineHandlingTest(unittest.TestCase):
    """Malformed blocked-hash lines must be rejected, not silently skipped."""

    def test_blank_lines_are_ignored(self):
        parsed = guard.parse_blocked_hashes("\n\n" + _digest("ENT-001") + "\n\n")
        self.assertEqual(parsed, [_digest("ENT-001")])

    def test_comment_lines_are_ignored(self):
        parsed = guard.parse_blocked_hashes("# header\n" + _digest("ENT-001") + "\n")
        self.assertEqual(parsed, [_digest("ENT-001")])

    def test_non_hex_line_raises(self):
        with self.assertRaises(guard.MalformedHashLineError):
            guard.parse_blocked_hashes("not-a-hex-digest\n")

    def test_wrong_length_hex_line_raises(self):
        with self.assertRaises(guard.MalformedHashLineError):
            guard.parse_blocked_hashes("deadbeef\n")

    def test_malformed_line_reports_line_number(self):
        with self.assertRaises(guard.MalformedHashLineError) as ctx:
            guard.parse_blocked_hashes(_digest("ENT-001") + "\nzzz\n")
        self.assertEqual(ctx.exception.line_number, 2)


class ExitCodeMappingTest(unittest.TestCase):
    """Exit codes must map deterministically to outcomes."""

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(guard.exit_code_for(leaks=[]), 0)

    def test_leak_scan_maps_to_nonzero(self):
        self.assertNotEqual(guard.exit_code_for(leaks=[("a.txt", 3)]), 0)

    def test_malformed_input_maps_to_distinct_code(self):
        self.assertNotEqual(
            guard.exit_code_for(leaks=[], malformed=True),
            guard.exit_code_for(leaks=[("a.txt", 3)]),
        )

    def test_exit_code_is_stable_across_calls(self):
        first = guard.exit_code_for(leaks=[("a.txt", 3)])
        second = guard.exit_code_for(leaks=[("a.txt", 3)])
        self.assertEqual(first, second)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: a token injected into a scanned file must be caught."""

    def test_injected_token_is_detected(self):
        blocked = {_digest("ENT-042")}
        lines = ["clean line", "prefix ENT-042 suffix", "another clean line"]
        leaks = guard.scan_lines(lines, blocked, salt=FIXED_SALT)
        self.assertEqual(leaks, [(2,)])

    def test_clean_file_yields_no_leaks(self):
        blocked = {_digest("ENT-042")}
        lines = ["clean line", "another clean line"]
        self.assertEqual(guard.scan_lines(lines, blocked, salt=FIXED_SALT), [])

    def test_token_split_across_tokens_is_not_a_false_positive(self):
        blocked = {_digest("ENT-042")}
        lines = ["ENT-04 2"]
        self.assertEqual(guard.scan_lines(lines, blocked, salt=FIXED_SALT), [])


if __name__ == "__main__":
    unittest.main()
