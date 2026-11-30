"""Unit tests for the pure hashing and matching logic of the entity leak guard.

Covers the Acceptance Criteria for the unit layer:
  * salted digest comparison
  * malformed-line handling in the blocked-hash file
  * exit-code mapping
  * the injected-token falsification case

All inputs are fixed (constant salt, constant fixtures); no clock or random
source feeds any asserted path, so every test is reproducible.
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


guard = _load_guard()

FIXED_SALT = "unit-test-salt-0001"
BLOCKED_TOKEN = "Zaphod Beeblebrox"


def _digest(token, salt=FIXED_SALT):
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


class SaltedDigestComparisonTest(unittest.TestCase):
    """Salted digest comparison: same token+salt matches, different salt does not."""

    def test_same_token_and_salt_matches(self):
        self.assertTrue(guard.digest_matches(BLOCKED_TOKEN, _digest(BLOCKED_TOKEN), FIXED_SALT))

    def test_different_salt_does_not_match(self):
        self.assertFalse(
            guard.digest_matches(BLOCKED_TOKEN, _digest(BLOCKED_TOKEN), "a-different-salt")
        )

    def test_different_token_does_not_match(self):
        self.assertFalse(
            guard.digest_matches("Arthur Dent", _digest(BLOCKED_TOKEN), FIXED_SALT)
        )

    def test_comparison_is_case_sensitive(self):
        self.assertFalse(
            guard.digest_matches(BLOCKED_TOKEN.lower(), _digest(BLOCKED_TOKEN), FIXED_SALT)
        )

    def test_plain_token_is_never_equal_to_a_digest(self):
        # Guards against a regression where the raw token is compared to the hash.
        self.assertFalse(guard.digest_matches(BLOCKED_TOKEN, BLOCKED_TOKEN, FIXED_SALT))


class MalformedLineHandlingTest(unittest.TestCase):
    """Malformed lines in the blocked-hash file are rejected, never silently skipped."""

    def test_blank_and_comment_lines_are_ignored(self):
        parsed = guard.parse_blocked_hashes(
            "\n# a comment\n" + _digest(BLOCKED_TOKEN) + "\n\n"
        )
        self.assertEqual(parsed, [_digest(BLOCKED_TOKEN)])

    def test_non_hex_line_raises(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes("not-a-hex-digest\n")

    def test_wrong_length_digest_raises(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes("abc123\n")

    def test_uppercase_hex_is_normalised(self):
        parsed = guard.parse_blocked_hashes(_digest(BLOCKED_TOKEN).upper() + "\n")
        self.assertEqual(parsed, [_digest(BLOCKED_TOKEN)])


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: 0 clean, 1 leak found, 2 malformed input."""

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(guard.exit_code_for([]), 0)

    def test_leak_maps_to_one(self):
        self.assertEqual(guard.exit_code_for([("src/App.java", 12)]), 1)

    def test_malformed_input_maps_to_two(self):
        self.assertEqual(guard.exit_code_for([], malformed=True), 2)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: inject a blocked token and prove the guard actually catches it.

    A green run on a clean tree proves nothing on its own. This test plants the
    token and asserts the guard reports the exact file and line, and that the
    reported finding never contains the blocked value itself.
    """

    def test_injected_token_is_detected_with_file_and_line(self):
        lines = [
            "public class Clean {",
            "    // nothing to see here",
            "    String name = \"" + BLOCKED_TOKEN + "\";",
            "}",
        ]
        findings = guard.scan_lines(
            "src/main/java/Clean.java", lines, [_digest(BLOCKED_TOKEN)], FIXED_SALT
        )
        self.assertEqual(len(findings), 1)
        path, line_no = findings[0]
        self.assertEqual(path, "src/main/java/Clean.java")
        self.assertEqual(line_no, 3)

    def test_finding_never_contains_the_blocked_value(self):
        lines = ["x = \"" + BLOCKED_TOKEN + "\""]
        findings = guard.scan_lines("a.txt", lines, [_digest(BLOCKED_TOKEN)], FIXED_SALT)
        rendered = guard.render_findings(findings)
        self.assertNotIn(BLOCKED_TOKEN, rendered)
        self.assertIn("a.txt", rendered)
        self.assertIn("1", rendered)

    def test_clean_lines_produce_no_findings(self):
        findings = guard.scan_lines(
            "a.txt", ["hello", "world"], [_digest(BLOCKED_TOKEN)], FIXED_SALT
        )
        self.assertEqual(findings, [])


if __name__ == "__main__":
    unittest.main()
