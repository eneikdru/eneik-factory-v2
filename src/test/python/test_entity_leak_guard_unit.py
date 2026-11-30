"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Covers Acceptance Criterion 1:
  - salted digest comparison
  - malformed-line handling
  - exit-code mapping
  - injected-token falsification case

All digests are computed with a fixed salt so the outcome is reproducible;
no wall-clock or random source is consulted by the code under test.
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
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


class SaltedDigestTest(unittest.TestCase):
    """Salted digest comparison: same token+salt -> same digest, salt matters."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_digest_is_deterministic_for_fixed_salt(self):
        first = self.guard.salted_digest("ENT-001", "fixed-salt")
        second = self.guard.salted_digest("ENT-001", "fixed-salt")
        self.assertEqual(first, second)

    def test_digest_matches_reference_sha256(self):
        expected = hashlib.sha256(b"fixed-salt:ENT-001").hexdigest()
        self.assertEqual(self.guard.salted_digest("ENT-001", "fixed-salt"), expected)

    def test_different_salt_produces_different_digest(self):
        a = self.guard.salted_digest("ENT-001", "salt-a")
        b = self.guard.salted_digest("ENT-001", "salt-b")
        self.assertNotEqual(a, b)

    def test_different_token_produces_different_digest(self):
        a = self.guard.salted_digest("ENT-001", "fixed-salt")
        b = self.guard.salted_digest("ENT-002", "fixed-salt")
        self.assertNotEqual(a, b)

    def test_digest_never_contains_plaintext_token(self):
        digest = self.guard.salted_digest("ENT-001", "fixed-salt")
        self.assertNotIn("ENT-001", digest)


class MalformedLineHandlingTest(unittest.TestCase):
    """Malformed blocked-hash lines must be rejected loudly, never silently skipped."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_blank_lines_are_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["", "   ", "\t"])
        self.assertEqual(parsed, set())

    def test_comment_lines_are_ignored(self):
        parsed = self.guard.parse_blocked_hashes(["# a comment", "  # indented comment"])
        self.assertEqual(parsed, set())

    def test_valid_hex_digest_is_accepted(self):
        digest = hashlib.sha256(b"x").hexdigest()
        parsed = self.guard.parse_blocked_hashes([digest])
        self.assertEqual(parsed, {digest})

    def test_non_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes(["not-a-hex-digest"])

    def test_wrong_length_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes(["deadbeef"])

    def test_malformed_line_is_not_silently_dropped(self):
        # A malformed line must abort parsing, not degrade to an empty blocklist.
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes([hashlib.sha256(b"ok").hexdigest(), "garbage"])


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: 0 = clean, 1 = leak found, 2 = guard error."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(findings=[], error=None), 0)

    def test_leak_findings_map_to_one(self):
        finding = self.guard.Finding(path="a.txt", line=3, digest="deadbeef")
        self.assertEqual(self.guard.exit_code_for(findings=[finding], error=None), 1)

    def test_guard_error_maps_to_two(self):
        self.assertEqual(
            self.guard.exit_code_for(findings=[], error=RuntimeError("boom")), 2
        )

    def test_error_takes_precedence_over_findings(self):
        finding = self.guard.Finding(path="a.txt", line=3, digest="deadbeef")
        self.assertEqual(
            self.guard.exit_code_for(findings=[finding], error=RuntimeError("boom")), 2
        )


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Severe test: inject a blocked token and prove the guard actually catches it.

    A guard that only ever reports 'clean' is not a guard. This test seeds a
    token whose digest is in the blocklist and asserts a finding is produced.
    """

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_injected_token_is_detected(self):
        salt = "fixed-salt"
        token = "ENT-042"
        blocked = {self.guard.salted_digest(token, salt)}
        content = "line one\nthis line leaks ENT-042 here\nline three\n"
        findings = self.guard.scan_text(
            path="fixture.txt", content=content, blocked_hashes=blocked, salt=salt
        )
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].path, "fixture.txt")
        self.assertEqual(findings[0].line, 2)

    def test_injected_token_finding_does_not_echo_plaintext(self):
        salt = "fixed-salt"
        token = "ENT-042"
        blocked = {self.guard.salted_digest(token, salt)}
        content = "this line leaks ENT-042 here\n"
        findings = self.guard.scan_text(
            path="fixture.txt", content=content, blocked_hashes=blocked, salt=salt
        )
        rendered = self.guard.render_findings(findings)
        self.assertNotIn(token, rendered)

    def test_unblocked_token_is_not_flagged(self):
        salt = "fixed-salt"
        blocked = {self.guard.salted_digest("ENT-042", salt)}
        content = "this line mentions ENT-007 only\n"
        findings = self.guard.scan_text(
            path="fixture.txt", content=content, blocked_hashes=blocked, salt=salt
        )
        self.assertEqual(findings, [])


if __name__ == "__main__":
    unittest.main()
