"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

Covers Acceptance Criterion 1:
  - salted digest comparison
  - malformed-line handling
  - exit-code mapping
  - injected-token falsification case

All nondeterministic inputs (salt, file paths) are injected so every
assertion is reproducible on the same commit.
"""

import hashlib
import importlib.util
import os
import sys
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(__file__)))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class SaltedDigestTest(unittest.TestCase):
    """Salted digest comparison must be deterministic for a fixed salt."""

    def setUp(self):
        self.guard = _load_guard()
        self.salt = "fixed-test-salt-0001"

    def test_same_token_same_salt_yields_same_digest(self):
        a = self.guard.salted_digest("ENT-001", self.salt)
        b = self.guard.salted_digest("ENT-001", self.salt)
        self.assertEqual(a, b)

    def test_different_salt_yields_different_digest(self):
        a = self.guard.salted_digest("ENT-001", self.salt)
        b = self.guard.salted_digest("ENT-001", "other-salt")
        self.assertNotEqual(a, b)

    def test_digest_is_sha256_hex(self):
        digest = self.guard.salted_digest("ENT-001", self.salt)
        self.assertEqual(len(digest), 64)
        int(digest, 16)  # raises if not hex

    def test_digest_matches_reference_construction(self):
        expected = hashlib.sha256((self.salt + "ENT-001").encode("utf-8")).hexdigest()
        self.assertEqual(self.guard.salted_digest("ENT-001", self.salt), expected)


class MatchingTest(unittest.TestCase):
    """Matching must find a blocked token and must not print it."""

    def setUp(self):
        self.guard = _load_guard()
        self.salt = "fixed-test-salt-0001"
        self.blocked = "ENT-042"
        self.blocked_digest = self.guard.salted_digest(self.blocked, self.salt)

    def test_clean_line_has_no_match(self):
        result = self.guard.scan_line(
            "public class Clean { }",
            blocked_digests={self.blocked_digest},
            salt=self.salt,
        )
        self.assertFalse(result.matched)

    def test_injected_token_is_detected(self):
        # Falsification case: a token that must be caught if the guard works.
        result = self.guard.scan_line(
            "String leaked = \"" + self.blocked + "\";",
            blocked_digests={self.blocked_digest},
            salt=self.salt,
        )
        self.assertTrue(result.matched)

    def test_match_does_not_expose_blocked_value(self):
        result = self.guard.scan_line(
            "String leaked = \"" + self.blocked + "\";",
            blocked_digests={self.blocked_digest},
            salt=self.salt,
        )
        self.assertNotIn(self.blocked, repr(result))


class MalformedLineTest(unittest.TestCase):
    """Malformed lines must be handled without crashing the scanner."""

    def setUp(self):
        self.guard = _load_guard()
        self.salt = "fixed-test-salt-0001"

    def test_empty_line_is_skipped(self):
        result = self.guard.scan_line("", blocked_digests=set(), salt=self.salt)
        self.assertFalse(result.matched)

    def test_binary_like_line_does_not_raise(self):
        result = self.guard.scan_line(
            "\x00\x01\x02 not utf8 \xff",
            blocked_digests=set(),
            salt=self.salt,
        )
        self.assertFalse(result.matched)

    def test_malformed_blocked_hash_file_is_reported(self):
        with self.assertRaises(self.guard.GuardConfigError):
            self.guard.parse_blocked_hashes(["not-a-hash", "also-bad"])


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping must be total and deterministic."""

    def setUp(self):
        self.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(matched=False, error=False), 0)

    def test_leak_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(matched=True, error=False), 0)

    def test_error_maps_to_distinct_nonzero(self):
        leak = self.guard.exit_code_for(matched=True, error=False)
        err = self.guard.exit_code_for(matched=False, error=True)
        self.assertNotEqual(err, 0)
        self.assertNotEqual(err, leak)


if __name__ == "__main__":
    unittest.main()
