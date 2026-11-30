#!/usr/bin/env python3
"""Falsification and regression suite for the blind SHA-256 leak guard.

These tests deliberately try to break the guard rather than confirm it works:

  * a blocked token injected into a fixture must produce a non-zero exit code;
  * the report must name only the hash prefix and the file path, never the
    plaintext token;
  * a clean tree must exit zero;
  * a registry containing a plaintext entry must be rejected (exit 2);
  * the guard must never print the plaintext it is looking for.

Run with:  python3 -m unittest scripts.test_entity_leak_guard -v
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

# A synthetic blocked name used only inside this test. It is never committed as
# a real blocked entity; the registry fixture is written to a temp directory.
SYNTHETIC_BLOCKED_NAME = "ZzqSyntheticLeakToken"


def sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        self._write_registry([sha256_hex(SYNTHETIC_BLOCKED_NAME)])

    def _write_registry(self, digests) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write(self, relative_path: str, content: str) -> str:
        full = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def _run(self, *extra):
        return subprocess.run(
            [sys.executable, GUARD, "--root", self.root, "--registry", self.registry, *extra],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_injected_blocked_token_fails_the_gate(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % SYNTHETIC_BLOCKED_NAME)
        result = self._run()
        self.assertNotEqual(result.returncode, 0, "guard must fail on an injected blocked token")
        self.assertEqual(result.returncode, 1, "leak must map to exit code 1")

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % SYNTHETIC_BLOCKED_NAME)
        result = self._run("--json")
        self.assertEqual(result.returncode, 1)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
        self.assertTrue(match["path"].endswith("leaky.py"))
        self.assertEqual(match["hash_prefix"], sha256_hex(SYNTHETIC_BLOCKED_NAME)[:12])
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, result.stderr)

    def test_clean_tree_passes(self) -> None:
        self._write("src/clean.py", "value = 'nothing_to_see'\n")
        result = self._run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_plaintext_registry_entry_is_rejected(self) -> None:
        self._write_registry([SYNTHETIC_BLOCKED_NAME])
        self._write("src/clean.py", "value = 'nothing_to_see'\n")
        result = self._run()
        self.assertEqual(result.returncode, 2, "a plaintext registry entry must be a config error")
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, result.stdout)

    def test_missing_registry_is_a_config_error(self) -> None:
        os.remove(self.registry)
        result = self._run()
        self.assertEqual(result.returncode, 2)

    def test_guard_never_prints_plaintext_on_leak(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % SYNTHETIC_BLOCKED_NAME)
        result = self._run()
        self.assertEqual(result.returncode, 1)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, result.stderr)

    def test_committed_registry_contains_only_hex_digests(self) -> None:
        committed = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
        with open(committed, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        for entry in payload.get("blocked_hashes", []):
            self.assertIsInstance(entry, str)
            self.assertEqual(len(entry), 64, "committed registry entries must be SHA-256 digests")
            self.assertTrue(all(c in "0123456789abcdef" for c in entry))


if __name__ == "__main__":
    unittest.main()
