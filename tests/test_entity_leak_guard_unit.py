"""Unit tests for pure hashing, matching and exit-code logic."""

import os
import tempfile
import unittest

from entity_leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    GuardConfigError,
    digest_token,
    exit_code_for,
    load_blocked_digests,
    scan_lines,
)

SALT = "test-salt-fixed"


class DigestTests(unittest.TestCase):
    def test_digest_is_deterministic_for_fixed_salt(self):
        self.assertEqual(
            digest_token("ENT-001", salt=SALT),
            digest_token("ENT-001", salt=SALT),
        )

    def test_digest_differs_across_salts(self):
        self.assertNotEqual(
            digest_token("ENT-001", salt="salt-a"),
            digest_token("ENT-001", salt="salt-b"),
        )

    def test_digest_is_64_hex_chars(self):
        value = digest_token("ENT-001", salt=SALT)
        self.assertEqual(len(value), 64)
        int(value, 16)


class MalformedLineTests(unittest.TestCase):
    def _write(self, content):
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".txt", delete=False, encoding="utf-8"
        )
        handle.write(content)
        handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_malformed_lines_are_skipped(self):
        good = digest_token("ENT-001", salt=SALT)
        path = self._write(
            "# comment\n\nnot-a-digest\n" + good + "\nzzzz\n"
        )
        digests = load_blocked_digests(path)
        self.assertEqual(digests, [good])

    def test_missing_digest_file_raises_config_error(self):
        with self.assertRaises(GuardConfigError):
            load_blocked_digests("/nonexistent/digest-file.txt")


class MatchingTests(unittest.TestCase):
    def test_injected_token_is_detected(self):
        blocked = [digest_token("ENT-042", salt=SALT)]
        lines = ["harmless line", "prefix ENT-042 suffix", "another line"]
        findings = scan_lines("fixture.txt", lines, blocked, salt=SALT)
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].line_number, 2)

    def test_clean_lines_produce_no_findings(self):
        blocked = [digest_token("ENT-042", salt=SALT)]
        findings = scan_lines("fixture.txt", ["nothing here"], blocked, salt=SALT)
        self.assertEqual(findings, [])

    def test_finding_render_never_contains_plaintext(self):
        blocked = [digest_token("ENT-042", salt=SALT)]
        findings = scan_lines("fixture.txt", ["ENT-042"], blocked, salt=SALT)
        self.assertNotIn("ENT-042", findings[0].render())


class ExitCodeTests(unittest.TestCase):
    def test_clean_maps_to_zero(self):
        self.assertEqual(exit_code_for([]), EXIT_CLEAN)

    def test_leak_maps_to_one(self):
        blocked = [digest_token("ENT-001", salt=SALT)]
        findings = scan_lines("f.txt", ["ENT-001"], blocked, salt=SALT)
        self.assertEqual(exit_code_for(findings), EXIT_LEAK)

    def test_usage_constant_is_two(self):
        self.assertEqual(EXIT_USAGE, 2)


if __name__ == "__main__":
    unittest.main()
