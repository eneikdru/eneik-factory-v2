#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard FAILS (non-zero exit) and that its report names only the hash
prefix and file path, never the plaintext token. A guard that only passes on a
clean tree is not proven to work; these tests try to break it.

Run with:
    python3 -m unittest discover -s src/test/python -p 'test_*.py'
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import sys
import tempfile
import unittest


REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must, not only passes when nothing is wrong."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write_registry(self, digests):
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_fixture(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_yields_nonzero_exit(self):
        secret = "InjectedBlockedToken"
        self._write_registry([_sha256(secret)])
        self._write_fixture("src/leak.py", "value = '%s'\n" % secret)

        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(exit_code, 1, "guard must fail when a blocked token is present")

    def test_report_names_only_hash_and_path(self):
        secret = "InjectedBlockedToken"
        digest = _sha256(secret)
        self._write_registry([digest])
        self._write_fixture("src/leak.py", "value = '%s'\n" % secret)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)
        rendered = guard.format_report(report)

        self.assertTrue(report.leaked)
        self.assertIn(digest[: guard.HASH_PREFIX_LEN], rendered)
        self.assertIn("leak.py", rendered)
        self.assertNotIn(secret, rendered, "report must never contain the plaintext name")

    def test_clean_tree_passes(self):
        self._write_registry([_sha256("SomeOtherBlockedName")])
        self._write_fixture("src/clean.py", "value = 'harmless'\n")

        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(exit_code, 0)

    def test_registry_rejects_plaintext_entry(self):
        self._write_registry(["plaintext-name-not-a-digest"])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(self.registry_path)

    def test_missing_registry_is_config_error(self):
        exit_code = guard.main(
            [
                "--root",
                self.root,
                "--registry",
                os.path.join(self.root, "does-not-exist.json"),
                "--quiet",
            ]
        )
        self.assertEqual(exit_code, 2)


if __name__ == "__main__":
    unittest.main()
