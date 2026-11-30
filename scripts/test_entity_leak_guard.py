#!/usr/bin/env python3
"""Falsification suite for the blind SHA-256 leak guard.

Every test here tries to make the guard fail when it must, rather than
confirming it passes when nothing is wrong (BARCAN-TAG-06, Popper).

Determinism: the injected blocked token is a fixed synthetic string whose
digest is computed at test time. No plaintext blocked name from the real
registry is ever written into the repository, and no test reads one.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402

# Fixed synthetic token used only inside temporary fixtures. It is not a real
# blocked name; it exists so the test can prove the guard detects a hit.
INJECTED_TOKEN = "zzq-synthetic-leak-token-0042"


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison."""

    def test_sha256_hex_is_lowercase_and_stable(self):
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))
        self.assertEqual(len(guard.sha256_hex("abc")), 64)
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc").lower())

    def test_injected_token_is_detected_and_report_names_only_hash_and_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            blocked = guard.load_blocked_hashes(registry)

            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)

            report = guard.scan(tmp, blocked, files=[target])

            self.assertTrue(report.leaked)
            self.assertEqual(len(report.matches), 1)
            match = report.matches[0]
            self.assertEqual(match.path, target)
            self.assertEqual(match.line, 1)
            self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])

            rendered = guard.format_report(report)
            self.assertIn("LEAK", rendered)
            self.assertIn(target, rendered)
            self.assertNotIn(INJECTED_TOKEN, rendered)

    def test_clean_tree_reports_no_matches(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            blocked = guard.load_blocked_hashes(registry)

            target = os.path.join(tmp, "clean.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing to see'\n")

            report = guard.scan(tmp, blocked, files=[target])
            self.assertFalse(report.leaked)
            self.assertEqual(report.matches, [])

    def test_adjacent_token_pair_is_hashed(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex("alpha beta")])
            blocked = guard.load_blocked_hashes(registry)

            target = os.path.join(tmp, "pair.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("x = 'alpha beta'\n")

            report = guard.scan(tmp, blocked, files=[target])
            self.assertTrue(report.leaked)


class RegistryValidationTest(unittest.TestCase):
    """Unit tests over the registry's code validation."""

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["not-a-hash"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_short_hex_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["deadbeef"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_non_hex_character_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_bare_list_registry_is_accepted(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump([guard.sha256_hex(INJECTED_TOKEN)], handle)
            blocked = guard.load_blocked_hashes(path)
            self.assertEqual(blocked, {guard.sha256_hex(INJECTED_TOKEN)})


class GuardCliTest(unittest.TestCase):
    """The exit code is the gate: prove it is non-zero on a leak."""

    def test_cli_returns_non_zero_on_injected_leak(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)

            completed = subprocess.run(
                [sys.executable, GUARD, "--root", tmp, "--registry", registry, "--json"],
                capture_output=True,
                text=True,
                check=False,
            )

            self.assertEqual(completed.returncode, 1, completed.stderr)
            payload = json.loads(completed.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(len(payload["matches"]), 1)
            self.assertNotIn(INJECTED_TOKEN, completed.stdout)

    def test_cli_returns_zero_on_clean_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            target = os.path.join(tmp, "clean.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = 'clean'\n")

            completed = subprocess.run(
                [sys.executable, GUARD, "--root", tmp, "--registry", registry, "--quiet"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(completed.returncode, 0, completed.stderr)

    def test_cli_returns_two_on_malformed_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["plaintext-name"])
            completed = subprocess.run(
                [sys.executable, GUARD, "--root", tmp, "--registry", registry, "--quiet"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(completed.returncode, 2)


class CleanRepositoryEndToEndTest(unittest.TestCase):
    """End-to-end: the real repository must scan clean."""

    def test_repository_scan_is_clean(self):
        registry = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
        blocked = guard.load_blocked_hashes(registry)
        report = guard.scan(REPO_ROOT, blocked)

        self.assertFalse(report.leaked, guard.format_report(report))
        self.assertEqual(report.matches, [])
        self.assertGreater(report.files_scanned, 0)


if __name__ == "__main__":
    unittest.main()
