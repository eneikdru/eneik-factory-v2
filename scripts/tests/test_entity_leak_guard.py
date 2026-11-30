#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately make the guard fail: a blocked token is injected
into a temporary fixture tree and the guard must return a non-zero exit code
and a report that names only the hash prefix and the file path.

The blocked token is never written into the repository as plaintext: the
test computes its SHA-256 at runtime and writes only the digest into a
temporary registry file.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: str, registry: str, extra_args=None):
    args = [sys.executable, GUARD, "--root", root, "--registry", registry, "--json"]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(args, capture_output=True, text=True, timeout=120)


class LeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must, not only passes when nothing is wrong."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = os.path.join(self.tmp.name, "tree")
        os.makedirs(self.root, exist_ok=True)
        self.registry = os.path.join(self.tmp.name, "blocked_hashes.json")

    def _write_registry(self, digests):
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_fixture(self, relative_path: str, content: str) -> str:
        full = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_injected_blocked_token_yields_non_zero_exit(self):
        token = "Zq7InjectedBlockedToken"
        self._write_registry([sha256_hex(token)])
        self._write_fixture("src/leaky.py", "value = '%s'\n" % token)

        result = run_guard(self.root, self.registry)

        self.assertNotEqual(result.returncode, 0, "guard must fail on an injected leak")
        self.assertEqual(result.returncode, 1, "leak must map to exit code 1")

    def test_report_names_only_hash_prefix_and_path(self):
        token = "Zq7InjectedBlockedToken"
        digest = sha256_hex(token)
        self._write_registry([digest])
        self._write_fixture("src/leaky.py", "value = '%s'\n" % token)

        result = run_guard(self.root, self.registry)
        payload = json.loads(result.stdout)

        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertTrue(match["path"].endswith("leaky.py"))
        self.assertEqual(match["hash_prefix"], digest[:12])
        self.assertNotIn(token, result.stdout, "report must never print the plaintext token")
        self.assertNotIn(token, result.stderr, "stderr must never print the plaintext token")

    def test_clean_tree_exits_zero(self):
        self._write_registry([sha256_hex("Zq7InjectedBlockedToken")])
        self._write_fixture("src/clean.py", "value = 'nothing to see'\n")

        result = run_guard(self.root, self.registry)
        payload = json.loads(result.stdout)

        self.assertEqual(result.returncode, 0)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])

    def test_registry_rejects_plaintext_entry(self):
        self._write_registry(["Zq7InjectedBlockedToken"])
        self._write_fixture("src/clean.py", "value = 1\n")

        result = run_guard(self.root, self.registry)

        self.assertEqual(result.returncode, 2, "a non-digest registry entry is a config error")

    def test_missing_registry_is_config_error(self):
        self._write_fixture("src/clean.py", "value = 1\n")
        missing = os.path.join(self.tmp.name, "does-not-exist.json")

        result = run_guard(self.root, missing)

        self.assertEqual(result.returncode, 2)

    def test_guard_never_holds_plaintext_in_repository(self):
        """The committed registry must contain digests only, never a name."""
        committed = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
        with open(committed, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        for entry in payload.get("blocked_hashes", []):
            self.assertEqual(len(entry), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in entry))


if __name__ == "__main__":
    unittest.main()
