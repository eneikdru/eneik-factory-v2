#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

Run with: python3 -m unittest scripts/test_entity_leak_guard.py -v
"""

from __future__ import annotations

import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout, redirect_stderr

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmpdir = self._tmp.name

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, name: str, content: str) -> str:
        path = os.path.join(self.tmpdir, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _manifest(self, names) -> str:
        path = os.path.join(self.tmpdir, "manifest.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(
                {"blocked_hashes": [guard.hash_name(n) for n in names]},
                handle,
            )
        return path

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/clean.py", "print('nothing to see')\n")
        manifest = self._manifest(["BlockedEntity"])

        out = io.StringIO()
        with redirect_stdout(out):
            code = guard.run([self.tmpdir], manifest, [".py"], [])

        self.assertEqual(code, 0)
        report = out.getvalue()
        self.assertIn("compared 1 hashes against 1 files", report)
        self.assertIn("0 match(es)", report)

    def test_injected_blocked_token_exits_nonzero_and_reports_hash_only(self) -> None:
        blocked_name = "BlockedEntity"
        self._write("src/leaky.py", "x = 1\nvalue = 'BlockedEntity'\n")
        manifest = self._manifest([blocked_name])

        out = io.StringIO()
        with redirect_stdout(out):
            code = guard.run([self.tmpdir], manifest, [".py"], [])

        self.assertEqual(code, 1)
        report = out.getvalue()
        self.assertIn("leaky.py:2: sha256:", report)
        self.assertIn(guard.hash_name(blocked_name)[: guard.HASH_PREFIX_LEN], report)
        self.assertNotIn(blocked_name, report)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source_path = os.path.join(
            os.path.dirname(os.path.abspath(__file__)),
            "entity_leak_guard.py",
        )
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn("BlockedEntity", source)

    def test_bad_manifest_exits_two(self) -> None:
        manifest = os.path.join(self.tmpdir, "bad.json")
        with open(manifest, "w", encoding="utf-8") as handle:
            handle.write("{\"blocked_hashes\": [\"not-a-hash\"]}")

        err = io.StringIO()
        with redirect_stderr(err):
            code = guard.run([self.tmpdir], manifest, [".py"], [])

        self.assertEqual(code, 2)
        self.assertIn("bad manifest", err.getvalue())


if __name__ == "__main__":
    unittest.main()
