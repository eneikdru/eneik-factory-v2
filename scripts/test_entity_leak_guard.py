#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard reports a leak and returns a non-zero exit code. A guard that
only passes on a clean tree has not been shown to catch anything.

Run with:  python3 -m unittest scripts/test_entity_leak_guard.py -v
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


class LeakGuardFalsificationTest(unittest.TestCase):

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _write_registry(self, digests):
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_file(self, relative, content):
        full = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_clean_tree_returns_zero(self):
        self._write_registry([])
        self._write_file("src/clean.py", "print('hello')\n")

        exit_code = guard.main([
            "--root", self.root,
            "--registry", self.registry_path,
            "--quiet",
        ])

        self.assertEqual(0, exit_code)

    def test_injected_blocked_token_returns_non_zero(self):
        blocked_name = "injected-blocked-token"
        self._write_registry([guard.sha256_hex(blocked_name)])
        self._write_file("src/leak.py", "value = '%s'\n" % blocked_name)

        exit_code = guard.main([
            "--root", self.root,
            "--registry", self.registry_path,
            "--quiet",
        ])

        self.assertNotEqual(0, exit_code)

    def test_report_names_only_hash_and_path(self):
        blocked_name = "injected-blocked-token"
        digest = guard.sha256_hex(blocked_name)
        self._write_registry([digest])
        leak_path = self._write_file("src/leak.py", "value = '%s'\n" % blocked_name)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual(leak_path, match.path)
        self.assertEqual(digest[:guard.HASH_PREFIX_LEN], match.hash_prefix)

        rendered = guard.format_report(report)
        self.assertNotIn(blocked_name, rendered)
        self.assertIn(match.hash_prefix, rendered)
        self.assertIn(leak_path, rendered)

    def test_registry_rejects_plaintext_entry(self):
        self._write_registry(["not-a-hash"])

        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(self.registry_path)

    def test_missing_registry_returns_usage_error(self):
        exit_code = guard.main([
            "--root", self.root,
            "--registry", os.path.join(self.root, "absent.json"),
            "--quiet",
        ])

        self.assertEqual(2, exit_code)


if __name__ == "__main__":
    unittest.main()
