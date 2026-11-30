"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

BARCAN-TAG-06: these tests falsify the guard rather than confirm it.
Every assertion is deterministic: the salt is fixed, no wall clock and no
random source is used anywhere in the exercised code path.
"""

import hashlib
import importlib.util
import io
import os
import sys
import unittest
from contextlib import redirect_stderr, redirect_stdout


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


class SaltedDigestTest(unittest.TestCase):
    """Salted digest comparison: the same token must hash identically for the
    same salt and differently for a different salt."""

    def setUp(self):
        self.guard = _load_guard()

    def test_digest_is_stable_for_fixed_salt(self):
        first = self.guard.salted_digest("ENT-042", "fixed-salt")
        second = self.guard.salted_digest("ENT-042", "fixed-salt")
        self.assertEqual(first, second)

    def test_digest_matches_reference_sha256(self):
        expected = hashlib.sha256(b"fixed-salt:ENT-042").hexdigest()
        self.assertEqual(self.guard.salted_digest("ENT-042", "fixed-salt"), expected)

    def test_digest_differs_for_different_salt(self):
        self.assertNotEqual(
            self.guard.salted_digest("ENT-042", "salt-a"),
            self.guard.salted_digest("ENT-042", "salt-b"),
        )

    def test_digest_differs_for_different_token(self):
        self.assertNotEqual(
            self.guard.salted_digest("ENT-042", "fixed-salt"),
            self.guard.salted_digest("ENT-043", "fixed-salt"),
        )

    def test_digest_never_contains_plaintext(self):
        digest = self.guard.salted_digest("ENT-042", "fixed-salt")
        self.assertNotIn("ENT-042", digest)


class BlockedHashLoadingTest(unittest.TestCase):
    """Malformed-line handling: blank lines and comments are skipped, a
    malformed digest line is rejected loudly instead of silently ignored."""

    def setUp(self):
        self.guard = _load_guard()

    def test_blank_and_comment_lines_are_skipped(self):
        raw = "\n# comment\n\n" + hashlib.sha256(b"x").hexdigest() + "\n"
        hashes = self.guard.parse_blocked_hashes(raw)
        self.assertEqual(len(hashes), 1)

    def test_malformed_digest_line_raises(self):
        raw = "not-a-hex-digest\n"
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes(raw)

    def test_short_digest_line_raises(self):
        raw = "abc123\n"
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes(raw)

    def test_empty_input_yields_empty_set(self):
        self.assertEqual(self.guard.parse_blocked_hashes("\n\n# only comments\n"), set())


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: clean -> 0, leak -> 1, malformed input -> 2."""

    def setUp(self):
        self.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(leaks=[], malformed=False), 0)

    def test_leak_maps_to_one(self):
        self.assertEqual(self.guard.exit_code_for(leaks=["a.txt:1"], malformed=False), 1)

    def test_malformed_maps_to_two(self):
        self.assertEqual(self.guard.exit_code_for(leaks=[], malformed=True), 2)

    def test_malformed_takes_precedence_over_leak(self):
        self.assertEqual(self.guard.exit_code_for(leaks=["a.txt:1"], malformed=True), 2)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification case: inject a blocked token into a file and prove the
    guard detects it. A guard that cannot be made to fail is not a guard."""

    def setUp(self):
        self.guard = _load_guard()
        self.salt = "fixed-salt"
        self.token = "ENT-042"
        self.blocked = {self.guard.salted_digest(self.token, self.salt)}

    def test_injected_token_is_detected(self):
        lines = ["clean line", "leaked " + self.token + " here"]
        leaks = self.guard.scan_lines(lines, self.blocked, self.salt)
        self.assertEqual(leaks, [2])

    def test_clean_lines_produce_no_leak(self):
        lines = ["clean line", "another clean line"]
        self.assertEqual(self.guard.scan_lines(lines, self.blocked, self.salt), [])

    def test_leak_report_does_not_print_blocked_value(self):
        lines = ["leaked " + self.token + " here"]
        leaks = self.guard.scan_lines(lines, self.blocked, self.salt)
        report = self.guard.format_leak_report("fixture.txt", leaks)
        self.assertIn("fixture.txt", report)
        self.assertIn("1", report)
        self.assertNotIn(self.token, report)


if __name__ == "__main__":
    unittest.main()
