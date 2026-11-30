#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

These tests deliberately try to break the guard rather than confirm it works:
  * a blocked token injected into a fixture must produce a non-zero exit code
  * the report must name only the hash prefix and the file path, never plaintext
  * a malformed registry (plaintext smuggled in) must be rejected with exit 2
  * a clean tree must pass with exit 0

No plaintext blocked name is committed. Fixtures are generated at test time
from a fixed seed so every run is reproducible.
"""

from __future__ import annotations

import json
import os
import random
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


SEED = 20261129


def _blocked_token() -> str:
    """Deterministically synthesise a blocked token that is not in the repo."""

    rng = random.Random(SEED)
    return "BlockedToken%08d" % rng.randint(0, 99_999_999)


def _write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison."""

    def test_sha256_hex_is_stable(self):
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))
        self.assertEqual(len(guard.sha256_hex("abc")), 64)

    def test_injected_token_is_matched(self):
        token = _blocked_token()
        blocked = {guard.sha256_hex(token)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("prefix %s suffix" % token, blocked, "fixture.py", 7, report)
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.py")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN])

    def test_report_never_contains_plaintext(self):
        token = _blocked_token()
        blocked = {guard.sha256_hex(token)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(token, blocked, "fixture.py", 1, report)
        rendered = guard.format_report(report)
        self.assertNotIn(token, rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_clean_line_does_not_match(self):
        blocked = {guard.sha256_hex(_blocked_token())}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "fixture.py", 1, report)
        self.assertFalse(report.leaked)


class RegistryValidationTest(unittest.TestCase):
    """A registry that could contain plaintext must be refused."""

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, ["Some Plaintext Name"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_valid_digest_registry_loads(self):
        digest = guard.sha256_hex(_blocked_token())
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, [digest])
            self.assertEqual(guard.load_blocked_hashes(path), {digest})


class EndToEndGateTest(unittest.TestCase):
    """Integration: drive main() against a seeded leaking tree."""

    def _seed_tree(self, tmp: str, token: str) -> None:
        with open(os.path.join(tmp, "leaking.py"), "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % token)

    def test_leaking_tree_returns_non_zero(self):
        token = _blocked_token()
        with tempfile.TemporaryDirectory() as tmp:
            self._seed_tree(tmp, token)
            registry = _write_registry(tmp, [guard.sha256_hex(token)])
            code = guard.main(["--root", tmp, "--registry", registry, "--quiet"])
            self.assertEqual(code, 1)

    def test_clean_tree_returns_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 1\n")
            registry = _write_registry(tmp, [guard.sha256_hex(_blocked_token())])
            code = guard.main(["--root", tmp, "--registry", registry, "--quiet"])
            self.assertEqual(code, 0)

    def test_malformed_registry_returns_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, ["not-a-digest"])
            code = guard.main(["--root", tmp, "--registry", registry, "--quiet"])
            self.assertEqual(code, 2)


if __name__ == "__main__":
    unittest.main()
