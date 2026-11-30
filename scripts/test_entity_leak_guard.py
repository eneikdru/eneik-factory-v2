#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Popper D008: a clean run proves nothing. These tests deliberately inject a
blocked token into a seeded tree and assert the gate refuses (non-zero exit)
and that the report names only the hash prefix and the file path.

No plaintext blocked name is committed: the fixture token is synthesised at
test time and only its SHA-256 digest is written to the temporary registry.

Run with:
    python3 -m unittest scripts.test_entity_leak_guard -v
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
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# Synthetic token used only inside the test process. It is never written to
# the repository; only its digest reaches the temporary registry file.
INJECTED_TOKEN = "Zq7SyntheticBlockedToken9X"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: str, registry: str, extra=None):
    argv = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra:
        argv.extend(extra)
    return subprocess.run(argv, capture_output=True, text=True, check=False)


class EntityLeakGuardFalsificationTest(unittest.TestCase):

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = self._tmp.name
        self.registry = os.path.join(self.tmp, "blocked_hashes.json")
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [sha256_hex(INJECTED_TOKEN)]}, handle)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _seed(self, name: str, body: str) -> str:
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree, exist_ok=True)
        path = os.path.join(tree, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(body)
        return tree

    def test_injected_blocked_token_is_detected_with_nonzero_exit(self):
        tree = self._seed("leaking.py", "value = '%s'\n" % INJECTED_TOKEN)
        result = run_guard(tree, self.registry)
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("LEAK DETECTED", result.stdout)

    def test_report_names_only_hash_prefix_and_path(self):
        tree = self._seed("leaking.py", "value = '%s'\n" % INJECTED_TOKEN)
        result = run_guard(tree, self.registry, extra=["--json"])
        self.assertEqual(1, result.returncode, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        match = payload["matches"][0]
        self.assertEqual(
            {"path", "line", "hash_prefix"}, set(match.keys())
        )
        self.assertTrue(match["path"].endswith("leaking.py"))
        self.assertEqual(sha256_hex(INJECTED_TOKEN)[:12], match["hash_prefix"])
        # The plaintext token must never appear in the report.
        self.assertNotIn(INJECTED_TOKEN, result.stdout)

    def test_clean_tree_exits_zero(self):
        tree = self._seed("clean.py", "value = 'nothing_to_see'\n")
        result = run_guard(tree, self.registry)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_registry_rejects_plaintext_entry(self):
        bad_registry = os.path.join(self.tmp, "bad.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": ["not-a-digest"]}, handle)
        tree = self._seed("clean.py", "value = 1\n")
        result = run_guard(tree, bad_registry)
        self.assertEqual(2, result.returncode, result.stderr)

    def test_missing_registry_is_a_config_error(self):
        tree = self._seed("clean.py", "value = 1\n")
        result = run_guard(tree, os.path.join(self.tmp, "absent.json"))
        self.assertEqual(2, result.returncode, result.stderr)


if __name__ == "__main__":
    unittest.main()
