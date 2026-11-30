"""Unit tests for the pure logic of the blind SHA-256 entity leak guard.

Covers the Acceptance Criteria:
  * salted digest comparison
  * malformed-line handling
  * exit-code mapping
  * injected-token falsification case
"""

from __future__ import annotations

import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "..", "scripts"))

import entity_leak_guard as guard  # noqa: E402


SALT = "test-salt"
BLOCKED_TOKEN = "AcmeCorp"


def blocked_digests() -> tuple:
    return (guard.salted_digest(BLOCKED_TOKEN, SALT),)


class SaltedDigestTest(unittest.TestCase):
    def test_digest_is_deterministic(self) -> None:
        first = guard.salted_digest("Entity", SALT)
        second = guard.salted_digest("Entity", SALT)
        self.assertEqual(first, second)
        self.assertEqual(len(first), 64)

    def test_digest_is_case_and_whitespace_insensitive(self) -> None:
        self.assertEqual(
            guard.salted_digest("  AcMeCorp  ", SALT),
            guard.salted_digest("acmecorp", SALT),
        )

    def test_different_salt_changes_digest(self) -> None:
        self.assertNotEqual(
            guard.salted_digest("Entity", "salt-a"),
            guard.salted_digest("Entity", "salt-b"),
        )

    def test_empty_salt_rejected(self) -> None:
        with self.assertRaises(guard.GuardConfigError):
            guard.salted_digest("Entity", "")


class ParseBlockedDigestsTest(unittest.TestCase):
    def test_ignores_blank_and_comment_lines(self) -> None:
        digest = guard.salted_digest(BLOCKED_TOKEN, SALT)
        parsed = guard.parse_blocked_digests(["", "# comment", digest, "   "])
        self.assertEqual(parsed, (digest,))

    def test_malformed_line_raises(self) -> None:
        with self.assertRaises(guard.GuardConfigError):
            guard.parse_blocked_digests(["not-a-digest"])

    def test_wrong_length_raises(self) -> None:
        with self.assertRaises(guard.GuardConfigError):
            guard.parse_blocked_digests(["a" * 63])

    def test_non_hex_raises(self) -> None:
        with self.assertRaises(guard.GuardConfigError):
            guard.parse_blocked_digests(["z" * 64])


class LineMatchingTest(unittest.TestCase):
    def test_matches_embedded_token(self) -> None:
        digest = guard.line_matches("owner: AcmeCorp (internal)", blocked_digests(), SALT)
        self.assertEqual(digest, guard.salted_digest(BLOCKED_TOKEN, SALT))

    def test_clean_line_returns_none(self) -> None:
        self.assertIsNone(guard.line_matches("owner: ENT-001", blocked_digests(), SALT))

    def test_empty_blocked_list_returns_none(self) -> None:
        self.assertIsNone(guard.line_matches("AcmeCorp", (), SALT))


class ScanTextTest(unittest.TestCase):
    def test_reports_file_and_line_without_plaintext(self) -> None:
        text = "line one\nAcmeCorp appears here\nline three\n"
        findings = guard.scan_text(text, "docs/example.md", blocked_digests(), SALT)
        self.assertEqual(len(findings), 1)
        finding = findings[0]
        self.assertEqual(finding.path, "docs/example.md")
        self.assertEqual(finding.line_number, 2)
        self.assertNotIn(BLOCKED_TOKEN, finding.render())
        self.assertNotIn(BLOCKED_TOKEN.lower(), finding.render().lower())

    def test_clean_text_has_no_findings(self) -> None:
        findings = guard.scan_text("ENT-001 SLOT-00\n", "a.txt", blocked_digests(), SALT)
        self.assertEqual(findings, [])


class ExitCodeMappingTest(unittest.TestCase):
    def test_clean_result_maps_to_zero(self) -> None:
        result = guard.ScanResult(findings=(), scanned_files=3)
        self.assertTrue(result.clean)
        self.assertEqual(result.exit_code(), guard.EXIT_CLEAN)
        self.assertEqual(result.exit_code(), 0)

    def test_leak_result_maps_to_one(self) -> None:
        finding = guard.Finding(path="a.txt", line_number=1, digest_prefix="deadbeef0000")
        result = guard.ScanResult(findings=(finding,), scanned_files=1)
        self.assertFalse(result.clean)
        self.assertEqual(result.exit_code(), guard.EXIT_LEAK)
        self.assertEqual(result.exit_code(), 1)

    def test_error_exit_code_is_two(self) -> None:
        self.assertEqual(guard.EXIT_ERROR, 2)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Popper D008: actively try to break the guard."""

    def test_injected_token_is_detected(self) -> None:
        # Simulate an operator pasting a real name into a source file.
        text = "public class Owner { String name = \"AcmeCorp\"; }"
        findings = guard.scan_text(text, "src/Owner.java", blocked_digests(), SALT)
        self.assertEqual(len(findings), 1)

    def test_injected_token_with_punctuation_is_detected(self) -> None:
        text = "see (AcmeCorp), then continue"
        findings = guard.scan_text(text, "notes.txt", blocked_digests(), SALT)
        self.assertEqual(len(findings), 1)

    def test_wrong_salt_does_not_match(self) -> None:
        text = "AcmeCorp"
        findings = guard.scan_text(text, "notes.txt", blocked_digests(), "other-salt")
        self.assertEqual(findings, [])


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
