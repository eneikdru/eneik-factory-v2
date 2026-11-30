#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

These tests deliberately inject a blocked token into a fixture tree and prove
the guard fails when it must. They never commit a plaintext blocked name: the
fixture token is generated inside the test, hashed, and only the digest is
written to the temporary registry.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when a blocked token is present."""

    def setUp(self) -> None:
        self.guard = _load_guard_module()
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-test-")
        # A token that is generated at test time, never committed anywhere.
        self.blocked_token = "injected_blocked_token_" + os.urandom(8).hex()
        self.registry_path = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump(
                {"blocked_hashes": [_sha256(self.blocked_token)]},
                handle,
            )

    def tearDown(self) -> None:
        for dirpath, dirnames, filenames in os.walk(self.tmpdir, topdown=False):
            for name in filenames:
                os.unlink(os.path.join(dirpath, name))
            for name in dirnames:
                os.rmdir(os.path.join(dirpath, name))
        os.rmdir(self.tmpdir)

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tmpdir, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_is_detected(self) -> None:
        self._write("src/leaking.py", "value = '%s'\n" % self.blocked_token)
        blocked = self.guard.load_blocked_hashes(self.registry_path)
        report = self.guard.scan(self.tmpdir, blocked)
        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertTrue(match.path.endswith("leaking.py"))
        self.assertEqual(_sha256(self.blocked_token)[:12], match.hash_prefix)

    def test_report_contains_only_hash_and_path(self) -> None:
        self._write("src/leaking.py", "value = '%s'\n" % self.blocked_token)
        blocked = self.guard.load_blocked_hashes(self.registry_path)
        report = self.guard.scan(self.tmpdir, blocked)
        rendered = self.guard.format_report(report)
        self.assertNotIn(self.blocked_token, rendered)
        self.assertIn("hash_prefix=", rendered)
        self.assertIn("leaking.py", rendered)

    def test_clean_tree_reports_clean(self) -> None:
        self._write("src/clean.py", "value = 'nothing_to_see_here'\n")
        blocked = self.guard.load_blocked_hashes(self.registry_path)
        report = self.guard.scan(self.tmpdir, blocked)
        self.assertFalse(report.leaked)
        self.assertIn("result: CLEAN", self.guard.format_report(report))

    def test_cli_exit_code_is_non_zero_on_leak(self) -> None:
        self._write("src/leaking.py", "value = '%s'\n" % self.blocked_token)
        result = subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                self.tmpdir,
                "--registry",
                self.registry_path,
                "--quiet",
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(1, result.returncode)

    def test_cli_exit_code_is_zero_on_clean_tree(self) -> None:
        self._write("src/clean.py", "value = 'nothing_to_see_here'\n")
        result = subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                self.tmpdir,
                "--registry",
                self.registry_path,
                "--quiet",
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(0, result.returncode)

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = os.path.join(self.tmpdir, "bad_registry.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": ["not-a-hash"]}, handle)
        with self.assertRaises(self.guard.RegistryError):
            self.guard.load_blocked_hashes(bad_registry)


if __name__ == "__main__":
    unittest.main()
