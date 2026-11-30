"""Unit tests for the pure hashing and matching logic.

Covers: salted digest comparison, malformed-line handling, exit-code mapping,
and the injected-token falsification case (Popper D008).
"""

from __future__ import annotations

import unittest

from tools.leakguard.guard import (
    EXIT_ALLOWED,
    EXIT_BLOCKED,
    EXIT_MALFORMED,
    GuardResult,
    LeakGuard,
    exit_code_for,
)
from tools.leakguard.registry import AnonymisationRegistry

SALT = "fixed-test-salt"
BLOCKED = "RealPersonName"


def _guard() -> LeakGuard:
    probe = LeakGuard(salt=SALT, digests=[])
    return LeakGuard(salt=SALT, digests=[probe.digest(BLOCKED)])


class SaltedDigestTests(unittest.TestCase):
    def test_digest_is_deterministic_for_fixed_salt(self) -> None:
        guard = _guard()
        self.assertEqual(guard.digest(BLOCKED), guard.digest(BLOCKED))

    def test_different_salt_yields_different_digest(self) -> None:
        a = LeakGuard(salt="salt-a", digests=[]).digest(BLOCKED)
        b = LeakGuard(salt="salt-b", digests=[]).digest(BLOCKED)
        self.assertNotEqual(a, b)

    def test_blocked_token_matches(self) -> None:
        self.assertTrue(_guard().is_blocked(BLOCKED))

    def test_clean_token_does_not_match(self) -> None:
        self.assertFalse(_guard().is_blocked("ENT-001"))

    def test_empty_salt_rejected(self) -> None:
        with self.assertRaises(ValueError):
            LeakGuard(salt="", digests=[])


class FalsificationTests(unittest.TestCase):
    """Injected-token falsification: a deliberately planted leak MUST be caught."""

    def test_injected_token_is_detected(self) -> None:
        guard = _guard()
        lines = ["harmless line", f"prefix {BLOCKED} suffix"]
        matches = guard.scan_lines("src/leak.py", lines)
        self.assertEqual(len(matches), 1)
        self.assertEqual(matches[0].line_number, 2)

    def test_injected_token_does_not_leak_value(self) -> None:
        guard = _guard()
        matches = guard.scan_lines("src/leak.py", [BLOCKED])
        self.assertEqual(len(matches), 1)
        self.assertNotIn(BLOCKED, repr(matches[0]))

    def test_clean_file_yields_no_matches(self) -> None:
        guard = _guard()
        self.assertEqual(guard.scan_lines("src/clean.py", ["ENT-001 SLOT-00"]), [])


class MalformedLineTests(unittest.TestCase):
    def test_malformed_lines_are_reported_not_dropped(self) -> None:
        lines = [
            "ENT-001 SLOT-00 " + "a" * 64,
            "garbage line",
            "ENT-002 SLOT-01 not-a-digest",
        ]
        registry = AnonymisationRegistry.parse(lines)
        self.assertEqual(len(registry.entries), 1)
        self.assertEqual(len(registry.malformed), 2)

    def test_blank_and_comment_lines_ignored(self) -> None:
        registry = AnonymisationRegistry.parse(["", "# comment", "   "])
        self.assertEqual(registry.entries, [])
        self.assertEqual(registry.malformed, [])


class ExitCodeMappingTests(unittest.TestCase):
    def test_clean_result_maps_to_allowed(self) -> None:
        self.assertEqual(exit_code_for(GuardResult()), EXIT_ALLOWED)

    def test_blocked_result_maps_to_blocked(self) -> None:
        guard = _guard()
        result = guard.scan_files([("f", [BLOCKED])])
        self.assertEqual(exit_code_for(result), EXIT_BLOCKED)

    def test_malformed_result_maps_to_malformed(self) -> None:
        result = GuardResult(malformed=["line 1: bad"])
        self.assertEqual(exit_code_for(result), EXIT_MALFORMED)

    def test_blocked_wins_over_malformed(self) -> None:
        guard = _guard()
        result = guard.scan_files([("f", [BLOCKED])])
        result.malformed.append("line 1: bad")
        self.assertEqual(exit_code_for(result), EXIT_BLOCKED)


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
