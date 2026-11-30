"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

Covers Acceptance Criterion 1:
  - salted digest comparison
  - malformed-line handling in the blocked-hash file
  - exit-code mapping
  - the injected-token falsification case

All inputs are fixed byte strings and a fixed salt; nothing here depends on
wall-clock time, RNG, or the ambient filesystem, so every outcome is
reproducible (BARCAN-TAG-06: no flaky hedging).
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
    """Salted digest comparison: the same token under two salts must differ."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_digest_is_salted(self):
        token = "ENT-042"
        salt_a = "salt-a"
        salt_b = "salt-b"
        digest_a = self.guard.salted_digest(token, salt_a)
        digest_b = self.guard.salted_digest(token, salt_b)
        self.assertNotEqual(digest_a, digest_b)

    def test_digest_matches_reference_sha256(self):
        token = "ENT-042"
        salt = "fixed-salt"
        expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()
        self.assertEqual(self.guard.salted_digest(token, salt), expected)

    def test_digest_is_stable_for_same_input(self):
        token = "ENT-007"
        salt = "fixed-salt"
        first = self.guard.salted_digest(token, salt)
        second = self.guard.salted_digest(token, salt)
        self.assertEqual(first, second)

    def test_matching_digest_is_detected(self):
        token = "ENT-042"
        salt = "fixed-salt"
        blocked = {self.guard.salted_digest(token, salt)}
        self.assertTrue(self.guard.is_blocked(token, salt, blocked))

    def test_non_matching_digest_is_not_detected(self):
        salt = "fixed-salt"
        blocked = {self.guard.salted_digest("ENT-042", salt)}
        self.assertFalse(self.guard.is_blocked("ENT-043", salt, blocked))


class MalformedBlockedHashFileTest(unittest.TestCase):
    """Malformed lines in the blocked-hash file must be rejected, not silently skipped."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_blank_and_comment_lines_are_ignored(self):
        raw = "\n# a comment\n\n" + "a" * 64 + "\n"
        parsed = self.guard.parse_blocked_hashes(raw)
        self.assertEqual(parsed, {"a" * 64})

    def test_short_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes("deadbeef\n")

    def test_non_hex_line_raises(self):
        with self.assertRaises(self.guard.MalformedBlockedHashError):
            self.guard.parse_blocked_hashes("z" * 64 + "\n")

    def test_malformed_line_reports_line_number(self):
        raw = "a" * 64 + "\n" + "not-a-hash\n"
        with self.assertRaises(self.guard.MalformedBlockedHashError) as ctx:
            self.guard.parse_blocked_hashes(raw)
        self.assertEqual(ctx.exception.line_number, 2)


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: clean -> 0, leak -> 1, malformed input -> 2."""

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(self.guard.exit_code_for(findings=[], malformed=False), 0)

    def test_leak_scan_maps_to_one(self):
        findings = [self.guard.Finding(path="src/Foo.java", line=12)]
        self.assertEqual(self.guard.exit_code_for(findings=findings, malformed=False), 1)

    def test_malformed_input_maps_to_two(self):
        self.assertEqual(self.guard.exit_code_for(findings=[], malformed=True), 2)

    def test_malformed_input_wins_over_leak(self):
        findings = [self.guard.Finding(path="src/Foo.java", line=12)]
        self.assertEqual(self.guard.exit_code_for(findings=findings, malformed=True), 2)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: actively inject a blocked token and prove the guard catches it.

    A green run on a clean tree is not evidence; the guard must be reachable
    from its own defect (ACP-108).
    """

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()

    def test_injected_token_is_found_with_file_and_line(self):
        salt = "fixed-salt"
        token = "ENT-042"
        blocked = {self.guard.salted_digest(token, salt)}
        content = "line one\nline two\nconst x = \"ENT-042\";\n"
        findings = self.guard.scan_text(
            path="src/main/java/Example.java",
            text=content,
            salt=salt,
            blocked=blocked,
        )
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].path, "src/main/java/Example.java")
        self.assertEqual(findings[0].line, 3)

    def test_finding_never_carries_the_blocked_value(self):
        salt = "fixed-salt"
        token = "ENT-042"
        blocked = {self.guard.salted_digest(token, salt)}
        findings = self.guard.scan_text(
            path="src/main/java/Example.java",
            text="const x = \"ENT-042\";\n",
            salt=salt,
            blocked=blocked,
        )
        rendered = self.guard.render_findings(findings)
        self.assertNotIn(token, rendered)

    def test_clean_text_produces_no_findings(self):
        salt = "fixed-salt"
        blocked = {self.guard.salted_digest("ENT-042", salt)}
        findings = self.guard.scan_text(
            path="src/main/java/Example.java",
            text="const x = \"ENT-043\";\n",
            salt=salt,
            blocked=blocked,
        )
        self.assertEqual(findings, [])


if __name__ == "__main__":
    unittest.main()
