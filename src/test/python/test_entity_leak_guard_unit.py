"""Unit tests for the pure hashing and matching logic of the leak guard.

Covers: salted digest comparison, malformed-line handling, exit-code mapping,
and the injected-token falsification case.
"""

import hashlib
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "..", "scripts"))

import entity_leak_guard as guard  # noqa: E402


class SaltedDigestTest(unittest.TestCase):
    def test_digest_is_salted_sha256(self):
        expected = hashlib.sha256(("salt" + "token").encode("utf-8")).hexdigest()
        self.assertEqual(guard.salted_digest("token", "salt"), expected)

    def test_digest_differs_by_salt(self):
        self.assertNotEqual(guard.salted_digest("token", "a"), guard.salted_digest("token", "b"))

    def test_none_token_rejected(self):
        with self.assertRaises(ValueError):
            guard.salted_digest(None)  # type: ignore[arg-type]


class ParseBlocklistTest(unittest.TestCase):
    def test_ignores_blank_and_comment_lines(self):
        digest = guard.salted_digest("x")
        parsed = guard.parse_blocklist(["", "   ", "# comment", digest])
        self.assertEqual(parsed, {digest})

    def test_malformed_line_raises(self):
        with self.assertRaises(guard.MalformedBlocklistError):
            guard.parse_blocklist(["not-a-digest"])

    def test_wrong_length_raises(self):
        with self.assertRaises(guard.MalformedBlocklistError):
            guard.parse_blocklist(["a" * 63])

    def test_non_hex_raises(self):
        with self.assertRaises(guard.MalformedBlocklistError):
            guard.parse_blocklist(["z" * 64])


class ScanTextTest(unittest.TestCase):
    def test_matches_token_on_known_line(self):
        digest = guard.salted_digest("secret")
        text = "clean line\ncontains secret here\nclean again\n"
        self.assertEqual(guard.scan_text(text, {digest}), [2])

    def test_no_match_returns_empty(self):
        digest = guard.salted_digest("secret")
        self.assertEqual(guard.scan_text("nothing to see\n", {digest}), [])

    def test_injected_token_falsification(self):
        """Popper D008: actively inject a blocked token and prove detection."""
        digest = guard.salted_digest("injected")
        text = "line one\nline two injected\nline three\n"
        hits = guard.scan_text(text, {digest})
        self.assertEqual(hits, [2], "injected token must be detected on its line")


class ExitCodeTest(unittest.TestCase):
    def test_clean_maps_to_zero(self):
        self.assertEqual(guard.exit_code_for([]), guard.EXIT_CLEAN)

    def test_leak_maps_to_one(self):
        findings = [guard.Finding(path="a.txt", line=1)]
        self.assertEqual(guard.exit_code_for(findings), guard.EXIT_LEAK)

    def test_finding_render_has_no_plaintext(self):
        rendered = guard.Finding(path="a.txt", line=7).render()
        self.assertIn("a.txt:7", rendered)
        self.assertNotIn("secret", rendered)


if __name__ == "__main__":
    unittest.main()
