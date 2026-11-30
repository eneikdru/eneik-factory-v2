#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard FAILS. A guard that is only ever observed on a clean tree is not
verified; it is merely unrefuted.

No plaintext blocked name is committed: the blocked digest is derived at test
time from a fixed seed string, so the repository never contains the name the
guard is meant to catch.

Run with:
    python3 -m unittest scripts.test_entity_leak_guard -v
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

# Fixed seed: the plaintext is never written to disk, only its digest is.
SEED_TOKEN = "fixture-blocked-token-7f3a"

sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison and report shape."""

    def test_sha256_hex_is_stable_and_lowercase(self) -> None:
        digest = guard.sha256_hex(SEED_TOKEN)
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertEqual(digest, guard.sha256_hex(SEED_TOKEN))

    def test_injected_token_is_detected(self) -> None:
        blocked = {guard.sha256_hex(SEED_TOKEN)}
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, "leaking.py")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % SEED_TOKEN)
            report = guard.scan(root, blocked)
        self.assertTrue(report.leaked, "guard must report a leak for an injected token")
        self.assertEqual(len(report.matches), 1)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        blocked = {guard.sha256_hex(SEED_TOKEN)}
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, "leaking.py")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % SEED_TOKEN)
            report = guard.scan(root, blocked)
        rendered = guard.format_report(report)
        self.assertNotIn(SEED_TOKEN, rendered, "report must never contain the plaintext name")
        match = report.matches[0]
        self.assertIn(match.hash_prefix, rendered)
        self.assertIn(match.path, rendered)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(SEED_TOKEN)[:guard.HASH_PREFIX_LEN])

    def test_clean_tree_reports_no_leak(self) -> None:
        blocked = {guard.sha256_hex(SEED_TOKEN)}
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, "clean.py")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing-to-see'\n")
            report = guard.scan(root, blocked)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_registry_rejects_plaintext_entry(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": [SEED_TOKEN]}, handle)
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)


class ProcessExitCodeTest(unittest.TestCase):
    """Integration tests over the guard's process boundary (the gate itself)."""

    def _run(self, root: str, registry: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, GUARD, "--root", root, "--registry", registry, "--json"],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leaking_tree_exits_non_zero(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": [guard.sha256_hex(SEED_TOKEN)]}, handle)
            with open(os.path.join(root, "leaking.py"), "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % SEED_TOKEN)
            result = self._run(root, registry)
        self.assertNotEqual(result.returncode, 0, "a leaking tree must fail the gate")
        self.assertNotIn(SEED_TOKEN, result.stdout)
        self.assertNotIn(SEED_TOKEN, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)

    def test_clean_tree_exits_zero(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": [guard.sha256_hex(SEED_TOKEN)]}, handle)
            with open(os.path.join(root, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing-to-see'\n")
            result = self._run(root, registry)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_missing_registry_exits_two(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            result = self._run(root, os.path.join(root, "absent.json"))
        self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
