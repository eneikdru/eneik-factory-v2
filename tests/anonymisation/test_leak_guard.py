"""Unit tests for pure hashing and matching logic (Popper falsification)."""

import unittest

from anonymisation.leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_MALFORMED,
    GuardResult,
    digest_token,
    load_blocked_digests,
    scan_text,
)

SALT = "test-salt"


class DigestTest(unittest.TestCase):
    def test_digest_is_deterministic(self):
        self.assertEqual(digest_token("alpha", SALT), digest_token("alpha", SALT))

    def test_digest_depends_on_salt(self):
        self.assertNotEqual(digest_token("alpha", SALT), digest_token("alpha", "other"))

    def test_digest_is_hex_sha256(self):
        digest = digest_token("alpha", SALT)
        self.assertEqual(len(digest), 64)
        int(digest, 16)


class LoadBlockedTest(unittest.TestCase):
    def test_comments_and_blanks_skipped(self):
        digests, malformed = load_blocked_digests(["# c", "", "alpha"], SALT)
        self.assertEqual(malformed, [])
        self.assertEqual(digests, {digest_token("alpha", SALT)})

    def test_malformed_line_reported_by_number(self):
        digests, malformed = load_blocked_digests(["alpha beta"], SALT)
        self.assertEqual(malformed, [1])
        self.assertEqual(digests, set())


class ScanTest(unittest.TestCase):
    def test_injected_token_is_detected(self):
        blocked = {digest_token("secret-token", SALT)}
        findings = scan_text("a.txt", "x secret-token y", blocked, SALT)
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].line_number, 1)
        self.assertEqual(findings[0].path, "a.txt")

    def test_finding_does_not_contain_blocked_value(self):
        blocked = {digest_token("secret-token", SALT)}
        findings = scan_text("a.txt", "secret-token", blocked, SALT)
        self.assertNotIn("secret-token", repr(findings[0]))

    def test_clean_text_has_no_findings(self):
        blocked = {digest_token("secret-token", SALT)}
        self.assertEqual(scan_text("a.txt", "nothing here", blocked, SALT), [])


class ExitCodeTest(unittest.TestCase):
    def test_clean_maps_to_zero(self):
        self.assertEqual(GuardResult().exit_code, EXIT_CLEAN)

    def test_leak_maps_to_one(self):
        blocked = {digest_token("secret-token", SALT)}
        result = GuardResult(findings=scan_text("a.txt", "secret-token", blocked, SALT))
        self.assertEqual(result.exit_code, EXIT_LEAK)

    def test_malformed_maps_to_two(self):
        self.assertEqual(GuardResult(malformed_lines=[3]).exit_code, EXIT_MALFORMED)


if __name__ == "__main__":
    unittest.main()
