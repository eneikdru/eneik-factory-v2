#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard fails (non-zero exit) and that its report names only the hash
prefix and file path, never the plaintext. They also assert the clean case
returns zero so the gate is proven to distinguish the two states.

Run with: python3 -m unittest scripts/test_entity_leak_guard.py -v
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# A fixed, deterministic blocked token. It is hashed here at test time and the
# plaintext is never written into the repository's registry file.
BLOCKED_TOKEN = "Zq7BlockedFixtureToken"


def sha256_hex(value: str) -> str:
    import hashlib
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardFalsificationTest(unittest.TestCase):

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [sha256_hex(BLOCKED_TOKEN)]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _run(self, scan_root: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, GUARD, "--root", scan_root, "--registry", self.registry, "--json"],
            capture_output=True,
            text=True,
        )

    def test_injected_blocked_token_causes_non_zero_exit(self) -> None:
        scan_root = os.path.join(self.root, "tree")
        os.makedirs(scan_root)
        leaking = os.path.join(scan_root, "leaking.py")
        with open(leaking, "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % BLOCKED_TOKEN)

        result = self._run(scan_root)

        self.assertNotEqual(result.returncode, 0, "guard must fail when a blocked token is present")
        report = json.loads(result.stdout)
        self.assertTrue(report["leaked"])
        self.assertEqual(len(report["matches"]), 1)
        match = report["matches"][0]
        self.assertEqual(match["path"], leaking)
        self.assertEqual(match["hash_prefix"], sha256_hex(BLOCKED_TOKEN)[:12])

    def test_report_never_contains_plaintext_token(self) -> None:
        scan_root = os.path.join(self.root, "tree")
        os.makedirs(scan_root)
        with open(os.path.join(scan_root, "leaking.py"), "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % BLOCKED_TOKEN)

        result = self._run(scan_root)

        self.assertNotIn(BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stderr)

    def test_clean_tree_exits_zero(self) -> None:
        scan_root = os.path.join(self.root, "tree")
        os.makedirs(scan_root)
        with open(os.path.join(scan_root, "clean.py"), "w", encoding="utf-8") as handle:
            handle.write("value = 'nothing_to_see'\n")

        result = self._run(scan_root)

        self.assertEqual(result.returncode, 0, "guard must pass on a clean tree")
        report = json.loads(result.stdout)
        self.assertFalse(report["leaked"])
        self.assertEqual(report["matches"], [])

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = os.path.join(self.root, "bad.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [BLOCKED_TOKEN]}, handle)

        result = subprocess.run(
            [sys.executable, GUARD, "--root", self.root, "--registry", bad_registry],
            capture_output=True,
            text=True,
        )

        self.assertEqual(result.returncode, 2, "a plaintext registry entry must be a config error")


if __name__ == "__main__":
    unittest.main()
