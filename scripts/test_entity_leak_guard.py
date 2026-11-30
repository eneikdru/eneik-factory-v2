#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

These tests deliberately inject a blocked token into a fixture tree and
assert that the guard fails (non-zero exit) and reports only the hash
prefix and file path. A guard that only passes on a clean tree is not a
guard; it must be proven to fail when it must.

Run with:
    python3 -m unittest scripts/test_entity_leak_guard.py -v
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

# The blocked token is generated at test time and never committed in
# plaintext. Only its SHA-256 digest is written to the fixture registry.
BLOCKED_TOKEN = "zq-blocked-fixture-token-7f3a"


def sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: str, registry: str, extra=None):
    cmd = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra:
        cmd.extend(extra)
    return subprocess.run(cmd, capture_output=True, text=True)


class EntityLeakGuardFalsificationTest(unittest.TestCase):

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [sha256_hex(BLOCKED_TOKEN)]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _write(self, relpath: str, content: str) -> str:
        full = os.path.join(self.root, relpath)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_injected_blocked_token_fails_with_nonzero_exit(self) -> None:
        self._write("src/leak.py", "value = '%s'\n" % BLOCKED_TOKEN)
        result = run_guard(self.root, self.registry)
        self.assertNotEqual(0, result.returncode,
                            "guard must fail when a blocked token is present")
        self.assertIn("LEAK", result.stdout)
        self.assertIn("src/leak.py", result.stdout)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        self._write("src/leak.py", "value = '%s'\n" % BLOCKED_TOKEN)
        result = run_guard(self.root, self.registry, extra=["--json"])
        self.assertNotEqual(0, result.returncode)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        match = payload["matches"][0]
        self.assertEqual("src/leak.py", match["path"])
        self.assertEqual(sha256_hex(BLOCKED_TOKEN)[:12], match["hash_prefix"])
        # The plaintext token must never appear in the report.
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_clean_tree_passes_with_zero_matches(self) -> None:
        self._write("src/clean.py", "value = 'nothing-to-see'\n")
        result = run_guard(self.root, self.registry)
        self.assertEqual(0, result.returncode,
                         "guard must pass on a clean tree")
        self.assertIn("result: CLEAN", result.stdout)

    def test_malformed_registry_is_a_config_error(self) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": ["not-a-hash"]}, handle)
        result = run_guard(self.root, self.registry)
        self.assertEqual(2, result.returncode,
                         "malformed registry must be a usage/config error")


if __name__ == "__main__":
    unittest.main()
