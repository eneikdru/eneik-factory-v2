#!/usr/bin/env python3
"""Acceptance tests for the blind SHA-256 entity leak guard.

Every test derives its blocked digest from a locally chosen plaintext that is
never written into the guard source or the registry fixture, so the guard's
own artefacts stay plaintext-free.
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

sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


class GuardAcceptanceTest(unittest.TestCase):
    def setUp(self) -> None:
        self.salt = "test-salt-not-a-secret"
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = self.tmp.name

    def _write(self, name: str, content: str) -> str:
        path = os.path.join(self.root, name)
        os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _registry(self, plaintexts) -> str:
        digests = [guard.sha256_hex(p, self.salt) for p in plaintexts]
        path = os.path.join(self.root, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": digests}, handle)
        return path

    def _run(self, *args: str) -> subprocess.CompletedProcess:
        env = dict(os.environ)
        env["ENTITY_LEAK_GUARD_SALT"] = self.salt
        return subprocess.run(
            [sys.executable, GUARD, *args],
            capture_output=True,
            text=True,
            env=env,
        )

    def test_leak_reports_file_and_line_and_exits_nonzero(self) -> None:
        blocked_name = "ZzqBlockedToken"
        registry = self._registry([blocked_name])
        self._write("clean.py", "print('hello')\n")
        self._write("leaky.py", "x = 1\nvalue = '%s'\n" % blocked_name)

        result = self._run("--root", self.root, "--registry", registry)

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("leaky.py:2", result.stdout)
        self.assertNotIn(blocked_name, result.stdout)
        self.assertNotIn(blocked_name, result.stderr)

    def test_clean_scan_exits_zero_and_prints_summary(self) -> None:
        registry = self._registry(["ZzqBlockedToken"])
        self._write("clean.py", "print('hello')\n")

        result = self._run("--root", self.root, "--registry", registry)

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("result: CLEAN", result.stdout)
        self.assertIn("compared", result.stdout)

    def test_missing_target_fails_loudly(self) -> None:
        registry = self._registry(["ZzqBlockedToken"])
        missing = os.path.join(self.root, "does-not-exist")

        result = self._run("--root", missing, "--registry", registry)

        self.assertEqual(result.returncode, 2)
        self.assertIn("does not exist", result.stderr)

    def test_missing_salt_fails_loudly(self) -> None:
        registry = self._registry(["ZzqBlockedToken"])
        env = dict(os.environ)
        env.pop("ENTITY_LEAK_GUARD_SALT", None)
        result = subprocess.run(
            [sys.executable, GUARD, "--root", self.root, "--registry", registry],
            capture_output=True,
            text=True,
            env=env,
        )
        self.assertEqual(result.returncode, 2)
        self.assertIn("missing salt", result.stderr)

    def test_registry_rejects_plaintext_entries(self) -> None:
        path = os.path.join(self.root, "bad.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": ["not-a-digest"]}, handle)
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        with open(GUARD, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn("ZzqBlockedToken", source)


if __name__ == "__main__":
    unittest.main()
