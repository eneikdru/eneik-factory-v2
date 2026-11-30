"""Unit tests for the pure hashing and matching logic of entity_leak_guard.py.

Covers the BARCAN-TAG-06 acceptance criteria for the pure layer:
  * salted digest comparison (same token, different salt -> different digest)
  * malformed-line handling in the blocked-hash file
  * exit-code mapping (0 clean, non-zero on leak, non-zero on config error)
  * injected-token falsification: a token that is NOT in the blocked set must
    not be reported, and a token that IS must be reported.

All nondeterminism is removed: the salt is fixed by the test, never read from
wall-clock or os.urandom.
"""

import hashlib
import importlib.util
import os
import sys
import unittest

_HERE = os.path.dirname(os.path.abspath(__file__))
_GUARD_PATH = os.path.join(_HERE, "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", _GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()

FIXED_SALT = "test-salt-0000"


def _digest(token: str, salt: str = FIXED_SALT) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


class SaltedDigestTest(unittest.TestCase):
    """Salted digest comparison is the core of the blind SHA-256 gate."""

    def test_same_token_same_salt_is_stable(self):
        self.assertEqual(_digest("ENT-001"), _digest("ENT-001"))

    def test_same_token_different_salt_differs(self):
        self.assertNotEqual(_digest("ENT-001", "salt-a"), _digest("ENT-001", "salt-b"))

    def test_digest_is_lowercase_hex_sha256(self):
        d = _digest("ENT-001")
        self.assertEqual(len(d), 64)
        self.assertEqual(d, d.lower())
        int(d, 16)  # raises if not hex

    def test_guard_digest_matches_reference(self):
        """The guard's own digest function must agree with the reference."""
        fn = getattr(guard, "salted_digest", None) or getattr(guard, "digest", None)
        self.assertIsNotNone(fn, "entity_leak_guard must expose a digest function")
        self.assertEqual(fn("ENT-001", FIXED_SALT), _digest("ENT-001"))


class MalformedLineTest(unittest.TestCase):
    """Malformed lines in the blocked-hash file must be rejected, not ignored."""

    def test_blank_lines_are_skipped(self):
        parse = getattr(guard, "parse_blocked_hashes", None)
        self.assertIsNotNone(parse, "entity_leak_guard must expose parse_blocked_hashes")
        parsed = parse(["", "   ", _digest("ENT-001")])
        self.assertEqual(parsed, {_digest("ENT-001")})

    def test_comment_lines_are_skipped(self):
        parse = guard.parse_blocked_hashes
        parsed = parse(["# header", _digest("ENT-002")])
        self.assertEqual(parsed, {_digest("ENT-002")})

    def test_non_hex_line_raises(self):
        parse = guard.parse_blocked_hashes
        with self.assertRaises(Exception):
            parse(["not-a-hash"])

    def test_wrong_length_line_raises(self):
        parse = guard.parse_blocked_hashes
        with self.assertRaises(Exception):
            parse(["abc123"])


class ExitCodeMappingTest(unittest.TestCase):
    """Exit codes are the machine-readable contract of the gate."""

    def test_clean_scan_maps_to_zero(self):
        code = guard.exit_code_for(findings=[], config_error=False)
        self.assertEqual(code, 0)

    def test_leak_maps_to_nonzero(self):
        code = guard.exit_code_for(findings=[("a.txt", 1)], config_error=False)
        self.assertNotEqual(code, 0)

    def test_config_error_maps_to_distinct_nonzero(self):
        leak = guard.exit_code_for(findings=[("a.txt", 1)], config_error=False)
        cfg = guard.exit_code_for(findings=[], config_error=True)
        self.assertNotEqual(cfg, 0)
        self.assertNotEqual(cfg, leak)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Popper-style falsification: actively try to break the matcher."""

    def test_injected_blocked_token_is_found(self):
        blocked = {_digest("ENT-007")}
        lines = ["harmless line", "prefix ENT-007 suffix"]
        findings = guard.scan_lines(lines, blocked, salt=FIXED_SALT)
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0][1], 2)

    def test_injected_clean_token_is_not_found(self):
        blocked = {_digest("ENT-007")}
        lines = ["ENT-008 is not blocked"]
        findings = guard.scan_lines(lines, blocked, salt=FIXED_SALT)
        self.assertEqual(findings, [])

    def test_finding_never_contains_the_blocked_value(self):
        blocked = {_digest("ENT-007")}
        findings = guard.scan_lines(["ENT-007"], blocked, salt=FIXED_SALT)
        self.assertEqual(len(findings), 1)
        rendered = repr(findings)
        self.assertNotIn("ENT-007", rendered)


if __name__ == "__main__":
    unittest.main()
