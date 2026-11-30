#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked token into a fixture tree and
assert that the guard (a) exits non-zero and (b) reports only the hash
prefix and file path, never the plaintext name.

Run with:  python3 -m pytest scripts/test_entity_leak_guard.py -q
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

# A synthetic blocked name used only inside this test fixture. It is never
# committed as a real blocked name; the registry stores only its digest.
INJECTED_NAME = "ZzInjectedBlockedTokenQq"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [sha256_hex(INJECTED_NAME)]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _write(self, relative: str, content: str) -> str:
        path = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _run(self, *extra: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, GUARD, "--root", self.root, "--registry", self.registry, *extra],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_clean_tree_exits_zero(self) -> None:
        self._write("src/clean.py", "print('nothing to see')\n")
        result = self._run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_injected_blocked_token_exits_non_zero(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % INJECTED_NAME)
        result = self._run()
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn("LEAK DETECTED", result.stdout)

    def test_report_contains_only_hash_prefix_and_path(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % INJECTED_NAME)
        result = self._run("--json")
        self.assertNotEqual(result.returncode, 0)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
        self.assertEqual(match["hash_prefix"], sha256_hex(INJECTED_NAME)[:12])
        self.assertNotIn(INJECTED_NAME, result.stdout)

    def test_registry_rejects_plaintext_entry(self) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [INJECTED_NAME]}, handle)
        result = self._run()
        self.assertEqual(result.returncode, 2, result.stdout)
        self.assertIn("not a SHA-256 hex digest", result.stderr)


if __name__ == "__main__":
    unittest.main()
