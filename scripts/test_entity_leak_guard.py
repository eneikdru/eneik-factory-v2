#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

Run with: python3 scripts/test_entity_leak_guard.py
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

BLOCKED_TOKEN = "ZetaBlockedEntityName"


def _sha256(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        self.hash_file = os.path.join(self.root, "blocked_hashes.json")
        with open(self.hash_file, "w", encoding="utf-8") as handle:
            json.dump({"hashes": [_sha256(BLOCKED_TOKEN)]}, handle)
        self.scan_dir = os.path.join(self.root, "tree")
        os.makedirs(self.scan_dir)

    def _run(self, *roots: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, GUARD, "--hashes", self.hash_file, *roots],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_injected_token_exits_non_zero_and_reports_only_hash_prefix(self) -> None:
        target = os.path.join(self.scan_dir, "leak.log")
        with open(target, "w", encoding="utf-8") as handle:
            handle.write("harmless line\n")
            handle.write(f"context bundle mentions {BLOCKED_TOKEN} here\n")

        result = self._run(self.scan_dir)

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn(target, result.stdout)
        self.assertIn(":2:", result.stdout)
        self.assertIn(_sha256(BLOCKED_TOKEN)[:12], result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        target = os.path.join(self.scan_dir, "clean.py")
        with open(target, "w", encoding="utf-8") as handle:
            handle.write("print('nothing to see')\n")

        result = self._run(self.scan_dir)

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("scanned 1 files", result.stdout)
        self.assertIn("compared 1 hashes", result.stdout)
        self.assertIn("0 match(es)", result.stdout)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        with open(GUARD, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(BLOCKED_TOKEN, source)

    def test_missing_hash_file_fails_closed(self) -> None:
        result = subprocess.run(
            [sys.executable, GUARD, "--hashes", os.path.join(self.root, "absent.json"), self.scan_dir],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
