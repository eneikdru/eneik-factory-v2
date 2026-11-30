"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

BARCAN-TAG-06: these tests falsify the guard rather than confirm it.
Every nondeterministic input (salt, fixture paths) is injected so the
outcome is reproducible on every run.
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


class SaltedDigestComparisonTest(unittest.TestCase):
    """Salted digest comparison must be exact and salt-sensitive."""

    def test_same_token_and_salt_produces_identical_digest(self):
        first = guard.salted_digest("ENT-001", "fixed-salt")
        second = guard.salted_digest("ENT-001", "fixed-salt")
        self.assertEqual(first, second)

    def test_different_salt_produces_different_digest(self):
        first = guard.salted_digest("ENT-001", "salt-a")
        second = guard.salted_digest("ENT-001", "salt-b")
        self.assertNotEqual(first, second)

    def test_digest_matches_independent_sha256_computation(self):
        expected = hashlib.sha256(b"fixed-salt:ENT-001").hexdigest()
        self.assertEqual(guard.salted_digest("ENT-001", "fixed-salt"), expected)

    def test_digest_is_lowercase_hex_of_expected_length(self):
        digest = guard.salted_digest("ENT-001", "fixed-salt")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        int(digest, 16)

    def test_matching_digest_is_detected(self):
        digest = guard.salted_digest("ENT-001", "fixed-salt")
        self.assertTrue(guard.digest_matches(digest, "ENT-001", "fixed-salt"))

    def test_non_matching_digest_is_rejected(self):
        digest = guard.salted_digest("ENT-001", "fixed-salt")
        self.assertFalse(guard.digest_matches(digest, "ENT-002", "fixed-salt"))

    def test_digest_comparison_is_constant_time_safe_on_length_mismatch(self):
        self.assertFalse(guard.digest_matches("deadbeef", "ENT-001", "fixed-salt"))


class MalformedLineHandlingTest(unittest.TestCase):
    """Malformed blocked-hash lines must be reported, never silently skipped."""

    def test_blank_lines_are_ignored(self):
        parsed = guard.parse_blocked_hashes(["", "   ", "\t"])
        self.assertEqual(parsed, [])

    def test_comment_lines_are_ignored(self):
        parsed = guard.parse_blocked_hashes(["# a comment", "  # indented comment"])
        self.assertEqual(parsed, [])

    def test_valid_line_is_parsed(self):
        digest = guard.salted_digest("ENT-001", "fixed-salt")
        parsed = guard.parse_blocked_hashes([digest])
        self.assertEqual(parsed, [digest])

    def test_malformed_line_raises_instead_of_being_dropped(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes(["not-a-hex-digest"])

    def test_short_hex_line_raises(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes(["deadbeef"])

    def test_malformed_line_error_names_the_line_number(self):
        with self.assertRaises(guard.MalformedBlockedHashError) as ctx:
            guard.parse_blocked_hashes(["", "not-a-hex-digest"])
        self.assertIn("2", str(ctx.exception))


class ExitCodeMappingTest(unittest.TestCase):
    """Exit codes must map deterministically to the three guard outcomes."""

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(guard.exit_code_for(guard.ScanOutcome.CLEAN), 0)

    def test_leak_scan_maps_to_nonzero(self):
        self.assertNotEqual(guard.exit_code_for(guard.ScanOutcome.LEAK), 0)

    def test_error_scan_maps_to_nonzero(self):
        self.assertNotEqual(guard.exit_code_for(guard.ScanOutcome.ERROR), 0)

    def test_leak_and_error_codes_are_distinct(self):
        self.assertNotEqual(
            guard.exit_code_for(guard.ScanOutcome.LEAK),
            guard.exit_code_for(guard.ScanOutcome.ERROR),
        )


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: a token injected into a clean tree must be caught."""

    def test_injected_token_is_detected_in_clean_text(self):
        blocked = {guard.salted_digest("ENT-001", "fixed-salt")}
        findings = guard.scan_text(
            "harmless line\nENT-001 appears here\n",
            blocked_hashes=blocked,
            salt="fixed-salt",
            token_candidates=["ENT-001"],
        )
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].line_number, 2)

    def test_clean_text_produces_no_findings(self):
        blocked = {guard.salted_digest("ENT-001", "fixed-salt")}
        findings = guard.scan_text(
            "harmless line\n",
            blocked_hashes=blocked,
            salt="fixed-salt",
            token_candidates=["ENT-001"],
        )
        self.assertEqual(findings, [])

    def test_finding_never_carries_the_blocked_value(self):
        blocked = {guard.salted_digest("ENT-001", "fixed-salt")}
        findings = guard.scan_text(
            "harmless line\nENT-001 appears here\n",
            blocked_hashes=blocked,
            salt="fixed-salt",
            token_candidates=["ENT-001"],
        )
        rendered = findings[0].render()
        self.assertNotIn("ENT-001", rendered)
        self.assertIn("2", rendered)


if __name__ == "__main__":
    unittest.main()
