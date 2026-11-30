#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard FAILS (non-zero exit, leak reported) rather than only proving it
passes on a clean tree. The blocked token is generated at test time and only
its SHA-256 digest is written to the registry, so no plaintext blocked name is
committed to the repository.

Run with:
    python3 -m pytest src/test/python/test_entity_leak_guard_falsification.py -q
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

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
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
    """Prove the guard fails when it must, not only when nothing is wrong."""

    def setUp(self) -> None:
        self.guard = _load_guard_module()
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")

    def _write_registry(self, digests):
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_tree(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_is_detected(self):
        # The blocked token is generated here and never committed; only its
        # digest reaches the registry file.
        blocked_token = "InjectedBlockedToken" + "XyZ"
        self._write_registry([_sha256(blocked_token)])
        self._write_tree("src/leaking_module.py", "value = '%s'\n" % blocked_token)

        blocked = self.guard.load_blocked_hashes(self.registry_path)
        report = self.guard.scan(self.root, blocked)

        self.assertTrue(report.leaked, "guard must report a leak for an injected blocked token")
        self.assertGreaterEqual(len(report.matches), 1)

    def test_report_names_only_hash_prefix_and_path(self):
        blocked_token = "InjectedBlockedToken" + "Qrs"
        self._write_registry([_sha256(blocked_token)])
        leaking_path = self._write_tree("src/leaking_module.py", "value = '%s'\n" % blocked_token)

        blocked = self.guard.load_blocked_hashes(self.registry_path)
        report = self.guard.scan(self.root, blocked)
        rendered = self.guard.format_report(report)

        self.assertIn(leaking_path, rendered, "report must name the leaking file path")
        self.assertIn(_sha256(blocked_token)[: self.guard.HASH_PREFIX_LEN], rendered,
                      "report must name the hash prefix")
        self.assertNotIn(blocked_token, rendered,
                         "report must never contain the plaintext blocked name")

    def test_cli_exit_code_is_non_zero_on_leak(self):
        blocked_token = "InjectedBlockedToken" + "Abc"
        self._write_registry([_sha256(blocked_token)])
        self._write_tree("src/leaking_module.py", "value = '%s'\n" % blocked_token)

        result = subprocess.run(
            [sys.executable, GUARD_PATH, "--root", self.root,
             "--registry", self.registry_path, "--quiet"],
            capture_output=True, text=True, check=False,
        )
        self.assertNotEqual(result.returncode, 0,
                            "guard must exit non-zero when a blocked token is present")

    def test_cli_exit_code_is_zero_on_clean_tree(self):
        self._write_registry([_sha256("SomeTokenThatIsNotPresent")])
        self._write_tree("src/clean_module.py", "value = 'nothing to see here'\n")

        result = subprocess.run(
            [sys.executable, GUARD_PATH, "--root", self.root,
             "--registry", self.registry_path, "--quiet"],
            capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 0,
                         "guard must exit zero on a clean tree")

    def test_registry_rejects_plaintext_entry(self):
        self._write_registry(["not-a-sha256-digest"])
        with self.assertRaises(self.guard.RegistryError):
            self.guard.load_blocked_hashes(self.registry_path)

    def test_missing_registry_is_a_config_error(self):
        result = subprocess.run(
            [sys.executable, GUARD_PATH, "--root", self.root,
             "--registry", os.path.join(self.root, "absent.json"), "--quiet"],
            capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 2,
                         "missing registry must be a usage/config error (exit 2)")


if __name__ == "__main__":
    unittest.main()
