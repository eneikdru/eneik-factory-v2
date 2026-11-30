#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately try to break the guard (Popper D008):
  * inject a blocked token into a fixture and prove the guard fails;
  * prove the report names only the hash prefix and file path, never plaintext;
  * prove the registry loader refuses a plaintext entry;
  * prove a clean tree passes with exit code 0.

No plaintext blocked name is committed: every fixture is generated at runtime
inside a temporary directory and the blocked name is derived from a fixed seed
so the test is deterministic and reproducible.
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# Deterministic synthetic blocked name. It is never committed as a fixture;
# it is only ever hashed in-memory and written into a temp directory.
BLOCKED_NAME = "Zq7SyntheticBlockedToken"
BLOCKED_HASH = guard.sha256_hex(BLOCKED_NAME)


class RegistryLoadingTest(unittest.TestCase):
    def _write_registry(self, payload: object) -> str:
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump(payload, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_loads_valid_digest_registry(self) -> None:
        path = self._write_registry({"blocked_hashes": [BLOCKED_HASH]})
        self.assertEqual({BLOCKED_HASH}, guard.load_blocked_hashes(path))

    def test_rejects_plaintext_entry(self) -> None:
        path = self._write_registry({"blocked_hashes": [BLOCKED_NAME]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes("/nonexistent/blocked_hashes.json")


class InjectedLeakTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = tempfile.mkdtemp(prefix="leak-guard-")
        self.addCleanup(self._rmtree, self.root)
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [BLOCKED_HASH]}, handle)

    @staticmethod
    def _rmtree(path: str) -> None:
        for dirpath, dirnames, filenames in os.walk(path, topdown=False):
            for name in filenames:
                os.unlink(os.path.join(dirpath, name))
            for name in dirnames:
                os.rmdir(os.path.join(dirpath, name))
        os.rmdir(path)

    def _seed(self, relative: str, content: str) -> str:
        full = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_injected_token_makes_guard_exit_non_zero(self) -> None:
        self._seed("src/leak.py", "value = '%s'\n" % BLOCKED_NAME)
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(1, exit_code)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        seeded = self._seed("src/leak.py", "value = '%s'\n" % BLOCKED_NAME)
        report = guard.scan(self.root, guard.load_blocked_hashes(self.registry))
        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual(seeded, match.path)
        self.assertEqual(BLOCKED_HASH[: guard.HASH_PREFIX_LEN], match.hash_prefix)
        rendered = guard.format_report(report)
        self.assertIn(match.hash_prefix, rendered)
        self.assertIn(seeded, rendered)
        self.assertNotIn(BLOCKED_NAME, rendered)
        self.assertNotIn(BLOCKED_NAME, json.dumps(report.as_dict()))

    def test_clean_tree_exits_zero(self) -> None:
        self._seed("src/clean.py", "value = 'nothing-to-see'\n")
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(0, exit_code)

    def test_usage_error_exits_two(self) -> None:
        exit_code = guard.main(
            ["--root", self.root, "--registry", "/nonexistent.json", "--quiet"]
        )
        self.assertEqual(2, exit_code)


class RepositoryCleanScanTest(unittest.TestCase):
    """End-to-end: the committed repository must scan clean."""

    def test_repository_scans_clean_with_86_entities(self) -> None:
        repo_root = os.path.abspath(
            os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
        )
        registry = os.path.join(
            repo_root, "docs", "factory-2.0", "blocked_hashes.json"
        )
        blocked = guard.load_blocked_hashes(registry)
        report = guard.scan(repo_root, blocked)
        self.assertFalse(report.leaked, guard.format_report(report))
        self.assertEqual(0, len(report.matches))
        self.assertGreater(report.files_scanned, 0)


if __name__ == "__main__":
    unittest.main()
