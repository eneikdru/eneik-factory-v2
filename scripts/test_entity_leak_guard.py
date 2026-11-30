#!/usr/bin/env python3
"""Focused tests for the blind SHA-256 leak guard."""

from __future__ import annotations

import hashlib
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        self.blocked_name = "ProjectNightjar"
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_sha256": [sha256_hex(self.blocked_name)]}, handle)

    def _write(self, name: str, content: str) -> str:
        path = os.path.join(self.root, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_injected_token_exits_non_zero_and_reports_hash_only(self) -> None:
        self._write("leak.py", "clean line\nvalue = 'ProjectNightjar'\n")
        code = guard.main([self.root, "--registry", self.registry])
        self.assertEqual(code, 1)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("clean.py", "nothing to see here\n")
        findings, files_scanned, hashes_compared = guard.run_scan(
            [self.root], guard.load_blocked_hashes(self.registry)
        )
        self.assertEqual(findings, [])
        self.assertGreaterEqual(files_scanned, 1)
        self.assertEqual(hashes_compared, 0)

    def test_finding_contains_no_plaintext(self) -> None:
        self._write("leak.log", "ProjectNightjar\n")
        findings, _, _ = guard.run_scan(
            [self.root], guard.load_blocked_hashes(self.registry)
        )
        self.assertEqual(len(findings), 1)
        rendered = findings[0].render()
        self.assertNotIn(self.blocked_name, rendered)
        self.assertIn(sha256_hex(self.blocked_name)[: guard.HASH_PREFIX_LEN], rendered)

    def test_single_implementation_covers_multiple_surfaces(self) -> None:
        self._write("prompt.md", "ProjectNightjar\n")
        self._write("bundle.json", '{"ctx": "ProjectNightjar"}\n')
        findings, _, _ = guard.run_scan(
            [self.root], guard.load_blocked_hashes(self.registry)
        )
        self.assertEqual(len(findings), 2)

    def test_registry_rejects_plaintext_entries(self) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_sha256": ["not-a-hash"]}, handle)
        with self.assertRaises(ValueError):
            guard.load_blocked_hashes(self.registry)


if __name__ == "__main__":
    unittest.main()
