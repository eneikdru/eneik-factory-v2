import hashlib
import importlib.util
import os
import sys
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


FIXED_SALT = "unit-test-salt-0001"
BLOCKED_TOKEN = "Zaphod-Beeblebrox-42"
CLEAN_TOKEN = "totally-ordinary-identifier"


def _digest(token: str, salt: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


class SaltedDigestComparisonTest(unittest.TestCase):
    """Falsification target: a token must only match when salt AND token agree."""

    def test_same_token_and_salt_matches(self):
        expected = _digest(BLOCKED_TOKEN, FIXED_SALT)
        self.assertTrue(guard.digest_matches(BLOCKED_TOKEN, FIXED_SALT, expected))

    def test_same_token_different_salt_does_not_match(self):
        expected = _digest(BLOCKED_TOKEN, FIXED_SALT)
        self.assertFalse(guard.digest_matches(BLOCKED_TOKEN, "other-salt", expected))

    def test_different_token_same_salt_does_not_match(self):
        expected = _digest(BLOCKED_TOKEN, FIXED_SALT)
        self.assertFalse(guard.digest_matches(CLEAN_TOKEN, FIXED_SALT, expected))

    def test_comparison_is_case_sensitive(self):
        expected = _digest(BLOCKED_TOKEN, FIXED_SALT)
        self.assertFalse(guard.digest_matches(BLOCKED_TOKEN.lower(), FIXED_SALT, expected))

    def test_empty_expected_digest_never_matches(self):
        self.assertFalse(guard.digest_matches(BLOCKED_TOKEN, FIXED_SALT, ""))

    def test_digest_is_stable_across_calls(self):
        first = guard.salted_digest(BLOCKED_TOKEN, FIXED_SALT)
        second = guard.salted_digest(BLOCKED_TOKEN, FIXED_SALT)
        self.assertEqual(first, second)
        self.assertEqual(first, _digest(BLOCKED_TOKEN, FIXED_SALT))


class MalformedLineHandlingTest(unittest.TestCase):
    """Falsification target: a broken blocked_hashes file must not silently pass."""

    def test_blank_lines_are_skipped(self):
        lines = ["", "   ", _digest(BLOCKED_TOKEN, FIXED_SALT), ""]
        parsed = guard.parse_blocked_hashes(lines)
        self.assertEqual(parsed, [_digest(BLOCKED_TOKEN, FIXED_SALT)])

    def test_comment_lines_are_skipped(self):
        lines = ["# header comment", _digest(BLOCKED_TOKEN, FIXED_SALT)]
        parsed = guard.parse_blocked_hashes(lines)
        self.assertEqual(parsed, [_digest(BLOCKED_TOKEN, FIXED_SALT)])

    def test_non_hex_line_raises(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes(["not-a-hex-digest"])

    def test_wrong_length_hex_line_raises(self):
        with self.assertRaises(guard.MalformedBlockedHashError):
            guard.parse_blocked_hashes(["abc123"])

    def test_uppercase_hex_is_normalised(self):
        upper = _digest(BLOCKED_TOKEN, FIXED_SALT).upper()
        parsed = guard.parse_blocked_hashes([upper])
        self.assertEqual(parsed, [upper.lower()])


class ExitCodeMappingTest(unittest.TestCase):
    """Falsification target: every outcome maps to exactly one deterministic code."""

    def test_clean_scan_maps_to_zero(self):
        self.assertEqual(guard.exit_code_for(leaks=[], errors=[]), 0)

    def test_leak_maps_to_blocked_code(self):
        self.assertEqual(
            guard.exit_code_for(leaks=[("a.txt", 3)], errors=[]),
            guard.EXIT_LEAK_DETECTED,
        )

    def test_error_maps_to_error_code(self):
        self.assertEqual(
            guard.exit_code_for(leaks=[], errors=["cannot read a.txt"]),
            guard.EXIT_SCAN_ERROR,
        )

    def test_leak_takes_precedence_over_error(self):
        self.assertEqual(
            guard.exit_code_for(leaks=[("a.txt", 3)], errors=["cannot read b.txt"]),
            guard.EXIT_LEAK_DETECTED,
        )

    def test_exit_codes_are_distinct(self):
        codes = {0, guard.EXIT_LEAK_DETECTED, guard.EXIT_SCAN_ERROR}
        self.assertEqual(len(codes), 3)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Popper severe test: plant the blocked token and prove the guard catches it."""

    def setUp(self):
        import tempfile

        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.blocked_file = self.root / "blocked_hashes.json"
        self.blocked_file.write_text(
            "{\"salt\": \"%s\", \"hashes\": [\"%s\"]}"
            % (FIXED_SALT, _digest(BLOCKED_TOKEN, FIXED_SALT)),
            encoding="utf-8",
        )

    def tearDown(self):
        self._tmp.cleanup()

    def test_injected_token_is_detected(self):
        target = self.root / "leaky.txt"
        target.write_text("prefix %s suffix\n" % BLOCKED_TOKEN, encoding="utf-8")
        leaks = guard.scan_paths([target], self.blocked_file)
        self.assertEqual(len(leaks), 1)
        self.assertEqual(leaks[0][0], str(target))
        self.assertEqual(leaks[0][1], 1)

    def test_clean_file_is_not_flagged(self):
        target = self.root / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        leaks = guard.scan_paths([target], self.blocked_file)
        self.assertEqual(leaks, [])

    def test_token_split_across_lines_is_not_a_false_positive(self):
        target = self.root / "split.txt"
        target.write_text("Zaphod-Beeble\nbrox-42\n", encoding="utf-8")
        leaks = guard.scan_paths([target], self.blocked_file)
        self.assertEqual(leaks, [])

    def test_report_never_prints_blocked_value(self):
        target = self.root / "leaky.txt"
        target.write_text("prefix %s suffix\n" % BLOCKED_TOKEN, encoding="utf-8")
        leaks = guard.scan_paths([target], self.blocked_file)
        rendered = guard.render_report(leaks, [])
        self.assertNotIn(BLOCKED_TOKEN, rendered)
        self.assertIn(str(target), rendered)
        self.assertIn(":1", rendered)


if __name__ == "__main__":
    unittest.main()
