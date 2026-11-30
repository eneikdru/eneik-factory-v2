#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

These tests prove the two acceptance falsification cases:
  * an injected blocked token is caught and the guard exits non-zero;
  * a clean tree exits zero and reports how many files/hashes were compared.
They also prove the guard never prints a plaintext blocked name.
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
        os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _blocked_file(self, names) -> str:
        digests = [guard.sha256_hex(n) for n in names]
        return self._write("blocked.json", json.dumps({"blocked_hashes": digests}))

    def test_injected_blocked_token_is_caught(self) -> None:
        blocked_name = "ProjectNightjar"
        blocked_path = self._blocked_file([blocked_name])
        target = self._write("artefact.txt", f"prefix {blocked_name} suffix\n")

        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = guard.main(["--blocked-hashes", blocked_path, "--target", target])

        self.assertEqual(code, 1)
        stdout = out.getvalue()
        self.assertIn(target, stdout)
        self.assertIn(":1:", stdout)
        self.assertIn(guard.sha256_hex(blocked_name)[:guard.HASH_PREFIX_LEN], stdout)
        # The guard must never print the plaintext blocked name.
        self.assertNotIn(blocked_name, stdout)
        self.assertNotIn(blocked_name, err.getvalue())

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        blocked_path = self._blocked_file(["ProjectNightjar", "ProjectOsprey"])
        self._write("clean.txt", "nothing to see here\n")

        out = io.StringIO()
        with redirect_stdout(out):
            code = guard.main(["--blocked-hashes", blocked_path, "--target", self.tmpdir])

        self.assertEqual(code, 0)
        stdout = out.getvalue()
        self.assertIn("compared 2 hashes", stdout)
        self.assertIn("0 finding(s)", stdout)
        self.assertNotIn("ProjectNightjar", stdout)
        self.assertNotIn("ProjectOsprey", stdout)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn("ProjectNightjar", source)
        self.assertNotIn("ProjectOsprey", source)

    def test_invalid_blocked_hash_file_is_configuration_error(self) -> None:
        bad = self._write("bad.json", json.dumps({"blocked_hashes": ["not-a-digest"]}))
        err = io.StringIO()
        with redirect_stderr(err):
            code = guard.main(["--blocked-hashes", bad, "--target", self.tmpdir])
        self.assertEqual(code, 2)


if __name__ == "__main__":
    unittest.main()
