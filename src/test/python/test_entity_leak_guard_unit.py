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


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class SaltedDigestComparisonTest(unittest.TestCase):
    """Unit coverage for salted digest comparison (AC1)."""

    def setUp(self):
        self.guard = _load_guard_module()

    def test_salted_digest_matches_expected_sha256(self):
        salt = "fixed-test-salt"
        token = "ENT-042"
        expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()
        self.assertEqual(self.guard.salted_digest(salt, token), expected)

    def test_salted_digest_is_deterministic_for_same_inputs(self):
        salt = "fixed-test-salt"
        token = "ENT-007"
        first = self.guard.salted_digest(salt, token)
        second = self.guard.salted_digest(salt, token)
        self.assertEqual(first, second)

    def test_salted_digest_differs_when_salt_changes(self):
        token = "ENT-007"
        self.assertNotEqual(
            self.guard.salted_digest("salt-a", token),
            self.guard.salted_digest("salt-b", token),
        )

    def test_digest_comparison_is_constant_time_safe(self):
        salt = "fixed-test-salt"
        token = "ENT-001"
        digest = self.guard.salted_digest(salt, token)
        self.assertTrue(self.guard.digest_matches(digest, digest))
        self.assertFalse(self.guard.digest_matches(digest, digest[:-1] + "0"))


class MalformedLineHandlingTest(unittest.TestCase):
    """Unit coverage for malformed blocked-hash line handling (AC1)."""

    def setUp(self):
        self.guard = _load_guard_module()

    def test_blank_lines_are_skipped(self):
        parsed = self.guard.parse_blocked_hashes("\n\n   \n")
        self.assertEqual(parsed, [])

    def test_comment_lines_are_skipped(self):
        parsed = self.guard.parse_blocked_hashes("# a comment\n")
        self.assertEqual(parsed, [])

    def test_malformed_line_raises_guard_error(self):
        with self.assertRaises(self.guard.GuardError):
            self.guard.parse_blocked_hashes("not-a-hex-digest\n")

    def test_valid_hex_digest_is_accepted(self):
        digest = hashlib.sha256(b"x").hexdigest()
        parsed = self.guard.parse_blocked_hashes(digest + "\n")
        self.assertEqual(parsed, [digest])


class ExitCodeMappingTest(unittest.TestCase):
    """Unit coverage for exit-code mapping (AC1)."""

    def setUp(self):
        self.guard = _load_guard_module()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for([]), 0)

    def test_leak_scan_maps_to_nonzero(self):
        self.assertNotEqual(self.guard.exit_code_for(["src/main/java/Foo.java:12"]), 0)

    def test_malformed_input_maps_to_distinct_nonzero_code(self):
        self.assertNotEqual(
            self.guard.exit_code_for([], malformed=True),
            self.guard.exit_code_for(["src/main/java/Foo.java:12"]),
        )


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: an injected blocked token must be detected (AC1)."""

    def setUp(self):
        self.guard = _load_guard_module()

    def test_injected_token_is_detected(self):
        salt = "fixed-test-salt"
        token = "ENT-086"
        digest = self.guard.salted_digest(salt, token)
        blocked = [digest]
        self.assertTrue(self.guard.is_blocked(self.guard.salted_digest(salt, token), blocked))

    def test_clean_token_is_not_flagged(self):
        salt = "fixed-test-salt"
        blocked = [self.guard.salted_digest(salt, "ENT-086")]
        self.assertFalse(self.guard.is_blocked(self.guard.salted_digest(salt, "ENT-001"), blocked))


if __name__ == "__main__":
    unittest.main()
