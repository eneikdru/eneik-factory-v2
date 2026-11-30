"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

BARCAN-TAG-06: these tests are falsification attempts, not confirmation runs.
Each test tries to make the guard accept a leak or reject a clean input.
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


class SaltedDigestTest(unittest.TestCase):
    """Salted digest comparison must be exact and salt-sensitive."""

    def setUp(self):
        self.guard = _load_guard()

    def test_same_token_same_salt_matches(self):
        digest = self.guard.salted_digest("ENT-001", "salt-a")
        self.assertTrue(self.guard.digest_matches("ENT-001", "salt-a", digest))

    def test_same_token_different_salt_does_not_match(self):
        digest = self.guard.salted_digest("ENT-001", "salt-a")
        self.assertFalse(self.guard.digest_matches("ENT-001", "salt-b", digest))

    def test_different_token_same_salt_does_not_match(self):
        digest = self.guard.salted_digest("ENT-001", "salt-a")
        self.assertFalse(self.guard.digest_matches("ENT-002", "salt-a", digest))

    def test_digest_is_sha256_hex(self):
        digest = self.guard.salted_digest("ENT-001", "salt-a")
        self.assertEqual(len(digest), 64)
        int(digest, 16)  # raises ValueError if not hex

    def test_digest_never_contains_plaintext(self):
        digest = self.guard.salted_digest("ENT-001", "salt-a")
        self.assertNotIn("ENT-001", digest)


class MalformedLineTest(unittest.TestCase):
    """Malformed blocked-hash lines must be rejected, never silently skipped."""

    def setUp(self):
        self.guard = _load_guard()

    def test_blank_lines_are_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["", "   ", "\t"])
        self.assertEqual(parsed, [])

    def test_valid_line_is_parsed(self):
        digest = hashlib.sha256(b"salt-a:ENT-001").hexdigest()
        parsed = self.guard.parse_blocked_hashes([digest])
        self.assertEqual(parsed, [digest])

    def test_non_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedHashLineError):
            self.guard.parse_blocked_hashes(["not-a-hash"])

    def test_wrong_length_line_raises(self):
        with self.assertRaises(self.guard.MalformedHashLineError):
            self.guard.parse_blocked_hashes(["abc123"])

    def test_comment_line_is_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["# comment", ""])
        self.assertEqual(parsed, [])


class ExitCodeMappingTest(unittest.TestCase):
    """Exit codes must map deterministically to outcomes."""

    def setUp(self):
        self.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(leaks=[], malformed=False), 0)

    def test_leak_scan_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(leaks=[("a.txt", 1)], malformed=False), 0)

    def test_malformed_scan_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(leaks=[], malformed=True), 0)

    def test_leak_and_malformed_are_distinct_codes(self):
        leak_code = self.guard.exit_code_for(leaks=[("a.txt", 1)], malformed=False)
        malformed_code = self.guard.exit_code_for(leaks=[], malformed=True)
        self.assertNotEqual(leak_code, malformed_code)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: a token injected into a file must be detected."""

    def setUp(self):
        self.guard = _load_guard()

    def test_injected_token_is_detected(self):
        salt = "salt-a"
        token = "ENT-001"
        blocked = [self.guard.salted_digest(token, salt)]
        content = "line one\nthis line leaks ENT-001 here\nline three\n"
        leaks = self.guard.scan_text(content, blocked, salt)
        self.assertEqual(leaks, [(2, token)])

    def test_clean_text_produces_no_leaks(self):
        salt = "salt-a"
        blocked = [self.guard.salted_digest("ENT-001", salt)]
        content = "line one\nline two\n"
        self.assertEqual(self.guard.scan_text(content, blocked, salt), [])

    def test_leak_report_does_not_contain_blocked_value(self):
        salt = "salt-a"
        token = "ENT-001"
        blocked = [self.guard.salted_digest(token, salt)]
        content = "leak ENT-001\n"
        leaks = self.guard.scan_text(content, blocked, salt)
        rendered = self.guard.render_report("a.txt", leaks)
        self.assertNotIn(token, rendered)
        self.assertIn("a.txt", rendered)
        self.assertIn("1", rendered)


if __name__ == "__main__":
    unittest.main()
