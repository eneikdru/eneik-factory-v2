"""Unit tests for the pure hashing/matching logic of entity_leak_guard.py.

Role: BARCAN-TAG-06 (QA Automation).

These tests exercise only pure functions (no filesystem, no subprocess) so they
are deterministic and fast. They cover:
  * salted SHA-256 digest comparison (match / no-match / wrong salt)
  * malformed blocked-hash line handling (blank, comment, bad length, non-hex)
  * exit-code mapping (clean -> 0, leak -> 1, usage/config error -> 2)
  * the injected-token falsification case: a token that is NOT in the block
    list must not be reported, and a token that IS must be reported.
"""

import hashlib
import importlib.util
import os
import sys
import unittest


_HERE = os.path.dirname(os.path.abspath(__file__))
_REPO_ROOT = os.path.abspath(os.path.join(_HERE, "..", "..", ".."))
_GUARD_PATH = os.path.join(_REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", _GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class SaltedDigestTest(unittest.TestCase):
    """Salted SHA-256 digest comparison."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_digest_is_salted_sha256(self):
        salt = "unit-test-salt"
        token = "ENT-042"
        expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()
        self.assertEqual(self.guard.salted_digest(salt, token), expected)

    def test_digest_differs_for_different_salts(self):
        token = "ENT-042"
        self.assertNotEqual(
            self.guard.salted_digest("salt-a", token),
            self.guard.salted_digest("salt-b", token),
        )

    def test_digest_differs_for_different_tokens(self):
        salt = "unit-test-salt"
        self.assertNotEqual(
            self.guard.salted_digest(salt, "ENT-042"),
            self.guard.salted_digest(salt, "ENT-043"),
        )

    def test_match_returns_true_for_known_digest(self):
        salt = "unit-test-salt"
        token = "ENT-042"
        digest = self.guard.salted_digest(salt, token)
        self.assertTrue(self.guard.digest_matches(salt, token, {digest}))

    def test_match_returns_false_for_unknown_digest(self):
        salt = "unit-test-salt"
        token = "ENT-042"
        other = self.guard.salted_digest(salt, "ENT-999")
        self.assertFalse(self.guard.digest_matches(salt, token, {other}))

    def test_match_returns_false_for_wrong_salt(self):
        token = "ENT-042"
        digest = self.guard.salted_digest("salt-a", token)
        self.assertFalse(self.guard.digest_matches("salt-b", token, {digest}))


class MalformedBlockedHashLineTest(unittest.TestCase):
    """Malformed blocked-hash lines must be rejected, not silently ignored."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_blank_and_comment_lines_are_skipped(self):
        lines = ["", "   ", "# a comment", "\t# indented comment"]
        parsed = self.guard.parse_blocked_hash_lines(lines)
        self.assertEqual(parsed, set())

    def test_valid_hex_line_is_accepted(self):
        digest = "a" * 64
        parsed = self.guard.parse_blocked_hash_lines([digest])
        self.assertEqual(parsed, {digest})

    def test_wrong_length_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hash_lines(["abc123"])

    def test_non_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hash_lines(["z" * 64])

    def test_uppercase_hex_is_normalised(self):
        digest = "A" * 64
        parsed = self.guard.parse_blocked_hash_lines([digest])
        self.assertEqual(parsed, {digest.lower()})


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: 0 clean, 1 leak, 2 usage/config error."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for_findings([]), 0)

    def test_leak_scan_maps_to_one(self):
        finding = self.guard.Finding(path="src/Foo.java", line=7, digest="a" * 64)
        self.assertEqual(self.guard.exit_code_for_findings([finding]), 1)

    def test_config_error_maps_to_two(self):
        self.assertEqual(self.guard.EXIT_USAGE_ERROR, 2)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Popper-style falsification: inject a token and prove detection."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_injected_blocked_token_is_detected(self):
        salt = "falsification-salt"
        blocked_token = "ENT-042"
        blocked = {self.guard.salted_digest(salt, blocked_token)}
        text = "line one\nconst x = 'ENT-042';\nline three\n"
        findings = self.guard.scan_text(
            path="src/Injected.java", text=text, salt=salt, blocked=blocked
        )
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].path, "src/Injected.java")
        self.assertEqual(findings[0].line, 2)

    def test_injected_clean_token_is_not_detected(self):
        salt = "falsification-salt"
        blocked = {self.guard.salted_digest(salt, "ENT-042")}
        text = "const x = 'ENT-777';\n"
        findings = self.guard.scan_text(
            path="src/Clean.java", text=text, salt=salt, blocked=blocked
        )
        self.assertEqual(findings, [])

    def test_finding_never_carries_the_blocked_value(self):
        salt = "falsification-salt"
        blocked_token = "ENT-042"
        blocked = {self.guard.salted_digest(salt, blocked_token)}
        text = "const x = 'ENT-042';\n"
        findings = self.guard.scan_text(
            path="src/Injected.java", text=text, salt=salt, blocked=blocked
        )
        rendered = self.guard.render_findings(findings)
        self.assertNotIn(blocked_token, rendered)
        self.assertIn("src/Injected.java", rendered)
        self.assertIn(":1", rendered)


if __name__ == "__main__":
    unittest.main()
