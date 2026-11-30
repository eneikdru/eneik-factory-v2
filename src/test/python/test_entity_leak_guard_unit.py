"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

BARCAN-TAG-06: these tests falsify the guard rather than confirm it.
Every assertion is about a real invocation of the module's pure functions;
nothing is mocked to return a canned verdict.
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


class SaltedDigestComparisonTest(unittest.TestCase):
    """Salted SHA-256 comparison must be exact and salt-sensitive."""

    def setUp(self):
        self.guard = _load_guard()

    def test_digest_matches_expected_sha256(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()
        self.assertEqual(self.guard.salted_digest(salt, token), expected)

    def test_digest_is_salt_sensitive(self):
        token = "ENT-042"
        self.assertNotEqual(
            self.guard.salted_digest("salt-a", token),
            self.guard.salted_digest("salt-b", token),
        )

    def test_digest_is_token_sensitive(self):
        salt = "fixed-test-salt"
        self.assertNotEqual(
            self.guard.salted_digest(salt, "ENT-042"),
            self.guard.salted_digest(salt, "ENT-043"),
        )

    def test_digest_is_deterministic_for_same_inputs(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        self.assertEqual(
            self.guard.salted_digest(salt, token),
            self.guard.salted_digest(salt, token),
        )

    def test_digest_never_contains_plaintext_token(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        self.assertNotIn(token, self.guard.salted_digest(salt, token))


class MalformedLineHandlingTest(unittest.TestCase):
    """Malformed blocked-hash lines must be reported, never silently skipped."""

    def setUp(self):
        self.guard = _load_guard()

    def test_blank_lines_are_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["", "   ", "\t"])
        self.assertEqual(parsed.hashes, [])
        self.assertEqual(parsed.malformed, [])

    def test_comment_lines_are_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["# a comment", "  # indented comment"])
        self.assertEqual(parsed.hashes, [])
        self.assertEqual(parsed.malformed, [])

    def test_valid_hex_digest_is_accepted(self):
        digest = hashlib.sha256(b"ENT-001").hexdigest()
        parsed = self.guard.parse_blocked_hashes([digest])
        self.assertEqual(parsed.hashes, [digest])
        self.assertEqual(parsed.malformed, [])

    def test_non_hex_line_is_reported_as_malformed(self):
        parsed = self.guard.parse_blocked_hashes(["not-a-hash"])
        self.assertEqual(parsed.hashes, [])
        self.assertEqual(len(parsed.malformed), 1)
        self.assertEqual(parsed.malformed[0].line_number, 1)

    def test_wrong_length_hex_line_is_reported_as_malformed(self):
        parsed = self.guard.parse_blocked_hashes(["deadbeef"])
        self.assertEqual(parsed.hashes, [])
        self.assertEqual(len(parsed.malformed), 1)

    def test_malformed_line_does_not_abort_parsing_of_later_valid_lines(self):
        digest = hashlib.sha256(b"ENT-002").hexdigest()
        parsed = self.guard.parse_blocked_hashes(["garbage", digest])
        self.assertEqual(parsed.hashes, [digest])
        self.assertEqual(len(parsed.malformed), 1)


class ExitCodeMappingTest(unittest.TestCase):
    """Exit codes must map deterministically to the three epistemic outcomes."""

    def setUp(self):
        self.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(leaks=[], malformed=[]), 0)

    def test_leak_scan_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(leaks=["a"], malformed=[]), 0)

    def test_malformed_only_scan_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(leaks=[], malformed=["a"]), 0)

    def test_leak_and_malformed_are_distinguishable(self):
        leak_code = self.guard.exit_code_for(leaks=["a"], malformed=[])
        malformed_code = self.guard.exit_code_for(leaks=[], malformed=["a"])
        self.assertNotEqual(leak_code, malformed_code)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: an injected blocked token must be detected."""

    def setUp(self):
        self.guard = _load_guard()

    def test_injected_token_is_detected_in_content(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        digest = self.guard.salted_digest(salt, token)
        content = "line one\nthis line leaks ENT-042 here\nline three\n"
        hits = self.guard.scan_content(content, salt=salt, blocked_hashes=[digest])
        self.assertEqual(len(hits), 1)
        self.assertEqual(hits[0].line_number, 2)

    def test_clean_content_produces_no_hits(self):
        salt = "fixed-test-salt"
        digest = self.guard.salted_digest(salt, "ENT-042")
        content = "nothing to see here\nENT-999 is not blocked\n"
        hits = self.guard.scan_content(content, salt=salt, blocked_hashes=[digest])
        self.assertEqual(hits, [])

    def test_hit_does_not_expose_blocked_value(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        digest = self.guard.salted_digest(salt, token)
        content = "leak: ENT-042\n"
        hits = self.guard.scan_content(content, salt=salt, blocked_hashes=[digest])
        self.assertEqual(len(hits), 1)
        rendered = self.guard.render_hit(hits[0])
        self.assertNotIn(token, rendered)
        self.assertIn("1", rendered)


if __name__ == "__main__":
    unittest.main()
