#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately try to break the guard rather than confirm it works:

  * a blocked token injected into a seeded tree must produce a non-zero exit;
  * the emitted report must name only the hash prefix and the file path, never
    the plaintext token;
  * a clean tree must produce exit code 0;
  * a registry containing a plaintext entry must be rejected (exit code 2).

The blocked digest is computed at test time from a fixture token, so no
plaintext blocked name is ever committed to the repository.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# Fixture token used only inside the temporary test tree. It is not a real
# blocked name; the test hashes it at runtime to build the registry.
FIXTURE_TOKEN = "fixture-blocked-token-7f3a"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: str, registry: str, extra_args=None):
    args = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(
        args,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
        check=False,
    )


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmp_root = self._tmp.name
        self.tree = os.path.join(self.tmp_root, "tree")
        os.makedirs(self.tree, exist_ok=True)
        self.registry = os.path.join(self.tmp_root, "blocked_hashes.json")

    def _write_registry(self, digests):
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_file(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tree, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_yields_non_zero_exit(self):
        self._write_registry([sha256_hex(FIXTURE_TOKEN)])
        self._write_file("src/leaky.py", "value = '%s'\n" % FIXTURE_TOKEN)

        result = run_guard(self.tree, self.registry)

        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("LEAK", result.stdout)
        self.assertIn("leaky.py", result.stdout)

    def test_report_names_only_hash_prefix_and_path(self):
        digest = sha256_hex(FIXTURE_TOKEN)
        self._write_registry([digest])
        self._write_file("src/leaky.py", "value = '%s'\n" % FIXTURE_TOKEN)

        result = run_guard(self.tree, self.registry, ["--json"])

        self.assertNotEqual(0, result.returncode)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        match = payload["matches"][0]
        self.assertEqual({"path", "line", "hash_prefix"}, set(match.keys()))
        self.assertTrue(match["path"].endswith("leaky.py"))
        self.assertEqual(digest[:12], match["hash_prefix"])
        self.assertNotIn(FIXTURE_TOKEN, result.stdout)
        self.assertNotIn(FIXTURE_TOKEN, result.stderr)

    def test_clean_tree_yields_zero_exit(self):
        self._write_registry([sha256_hex(FIXTURE_TOKEN)])
        self._write_file("src/clean.py", "value = 'nothing-to-see'\n")

        result = run_guard(self.tree, self.registry)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_plaintext_registry_entry_is_rejected(self):
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [FIXTURE_TOKEN]}, handle)
        self._write_file("src/clean.py", "value = 1\n")

        result = run_guard(self.tree, self.registry)

        self.assertEqual(2, result.returncode, result.stdout + result.stderr)
        self.assertIn("not a SHA-256 hex digest", result.stderr)

    def test_missing_registry_is_a_config_error(self):
        self._write_file("src/clean.py", "value = 1\n")
        missing = os.path.join(self.tmp_root, "does-not-exist.json")

        result = run_guard(self.tree, missing)

        self.assertEqual(2, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
