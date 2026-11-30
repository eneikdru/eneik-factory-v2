"""Unit tests for the pure hashing and matching logic.

Covers: salted digest comparison, malformed-line handling, exit-code
mapping, and the injected-token falsification case.
"""

import unittest

from tools.leak_guard.guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    GuardConfig,
    GuardResult,
    LeakGuard,
    MalformedRegistryLine,
    digest_token,
    load_blocked_digests,
    parse_blocked_line,
)

SALT = "test-salt"
BLOCKED_VALUE = "Acme Corporation"
ENTITY_ID = "ENT-001"


class DigestTests(unittest.TestCase):
    def test_digest_is_deterministic_for_same_salt(self):
        self.assertEqual(
            digest_token(BLOCKED_VALUE, SALT),
            digest_token(BLOCKED_VALUE, SALT),
        )

    def test_digest_differs_for_different_salt(self):
        self.assertNotEqual(
            digest_token(BLOCKED_VALUE, SALT),
            digest_token(BLOCKED_VALUE, "other-salt"),
        )

    def test_digest_is_64_lowercase_hex(self):
        digest = digest_token(BLOCKED_VALUE, SALT)
        self.assertEqual(len(digest), 64)
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_digest_does_not_contain_plaintext(self):
        self.assertNotIn("Acme", digest_token(BLOCKED_VALUE, SALT))


class ParseTests(unittest.TestCase):
    def test_parses_valid_line(self):
        digest = digest_token(BLOCKED_VALUE, SALT)
        entity_id, parsed = parse_blocked_line("{0}\t{1}".format(ENTITY_ID, digest))
        self.assertEqual(entity_id, ENTITY_ID)
        self.assertEqual(parsed, digest)

    def test_rejects_blank_line(self):
        with self.assertRaises(MalformedRegistryLine):
            parse_blocked_line("   ")

    def test_rejects_missing_separator(self):
        with self.assertRaises(MalformedRegistryLine):
            parse_blocked_line("ENT-001 deadbeef")

    def test_rejects_bad_entity_id(self):
        digest = digest_token(BLOCKED_VALUE, SALT)
        with self.assertRaises(MalformedRegistryLine):
            parse_blocked_line("ENTITY-1\t{0}".format(digest))

    def test_rejects_bad_digest(self):
        with self.assertRaises(MalformedRegistryLine):
            parse_blocked_line("ENT-001\tnot-a-digest")

    def test_malformed_lines_become_findings(self):
        digest = digest_token(BLOCKED_VALUE, SALT)
        lines = [
            "{0}\t{1}".format(ENTITY_ID, digest),
            "garbage line",
        ]
        digests, findings = load_blocked_digests(lines)
        self.assertIn(digest, digests)
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].line_number, 2)


class MatchingTests(unittest.TestCase):
    def setUp(self):
        self.config = GuardConfig(salt=SALT)
        self.digest = digest_token(BLOCKED_VALUE, SALT)
        self.guard = LeakGuard({self.digest: ENTITY_ID}, self.config)

    def test_clean_line_produces_no_findings(self):
        self.assertEqual(self.guard.scan_line("a.txt", 1, "nothing to see here"), [])

    def test_injected_token_is_found(self):
        findings = self.guard.scan_line("a.txt", 7, "owner = '{0}'".format(BLOCKED_VALUE))
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].entity_id, ENTITY_ID)
        self.assertEqual(findings[0].line_number, 7)

    def test_finding_does_not_render_blocked_value(self):
        findings = self.guard.scan_line("a.txt", 3, BLOCKED_VALUE)
        rendered = findings[0].render()
        self.assertNotIn(BLOCKED_VALUE, rendered)
        self.assertIn("a.txt:3", rendered)

    def test_wrong_salt_does_not_match(self):
        other = LeakGuard({self.digest: ENTITY_ID}, GuardConfig(salt="wrong"))
        self.assertEqual(other.scan_line("a.txt", 1, BLOCKED_VALUE), [])


class ExitCodeTests(unittest.TestCase):
    def test_clean_result_maps_to_clean_exit(self):
        self.assertEqual(GuardResult().exit_code, EXIT_CLEAN)

    def test_blocked_result_maps_to_leak_exit(self):
        guard = LeakGuard({digest_token(BLOCKED_VALUE, SALT): ENTITY_ID}, GuardConfig(salt=SALT))
        result = GuardResult(findings=guard.scan_text("a.txt", BLOCKED_VALUE))
        self.assertEqual(result.exit_code, EXIT_LEAK)


if __name__ == "__main__":
    unittest.main()
