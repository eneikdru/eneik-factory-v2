#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

These tests prove:
  * an injected blocked token is detected and the guard exits non-zero;
  * the report contains only path, line number and hash prefix;
  * a clean tree exits zero and reports files/hashes compared;
  * the guard's own source and output never contain a plaintext blocked name.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout, redirect_stderr

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "ZzBlockedEntityNameQq"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.manifest = os.path.join(self.root, "blocked_hashes.json")
        with open(self.manifest, "w", encoding="utf-8") as handle:
            json.dump({"hashes": [BLOCKED_HASH]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _write(self, relative_path: str, content: str) -> str:
        path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _run(self, root: str) -> tuple:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = guard.main(["--root", root, "--manifest", self.manifest])
        return code, stdout.getvalue(), stderr.getvalue()

    def test_injected_blocked_token_is_detected(self) -> None:
        self._write("src/Leak.java", "class Leak {\n  String s = \"%s\";\n}\n" % BLOCKED_NAME)
        code, out, _ = self._run(self.root)
        self.assertEqual(code, 1)
        self.assertIn("BLOCKED HASH MATCHES: 1", out)
        self.assertIn("hash_prefix=%s" % BLOCKED_HASH[: guard.HASH_PREFIX_LEN], out)
        self.assertIn("Leak.java:2", out)

    def test_report_never_contains_plaintext_name(self) -> None:
        self._write("src/Leak.java", "String s = \"%s\";\n" % BLOCKED_NAME)
        code, out, err = self._run(self.root)
        self.assertEqual(code, 1)
        self.assertNotIn(BLOCKED_NAME, out)
        self.assertNotIn(BLOCKED_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/Clean.java", "class Clean {}\n")
        self._write("docs/notes.md", "nothing to see here\n")
        code, out, _ = self._run(self.root)
        self.assertEqual(code, 0)
        self.assertIn("No blocked hash matches.", out)
        self.assertIn("Compared 2 files against 1 blocked hashes.", out)

    def test_all_surfaces_are_covered_by_one_implementation(self) -> None:
        self._write("src/a.java", "String s = \"%s\";\n" % BLOCKED_NAME)
        self._write("prompts/p.md", "prompt mentions %s\n" % BLOCKED_NAME)
        self._write("logs/l.log", "log line %s\n" % BLOCKED_NAME)
        self._write("context/c.json", "{\"k\": \"%s\"}\n" % BLOCKED_NAME)
        code, out, _ = self._run(self.root)
        self.assertEqual(code, 1)
        self.assertIn("BLOCKED HASH MATCHES: 4", out)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(BLOCKED_NAME, source)

    def test_missing_manifest_is_config_error(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = guard.main(["--root", self.root, "--manifest", os.path.join(self.root, "nope.json")])
        self.assertEqual(code, 2)


if __name__ == "__main__":
    unittest.main()
