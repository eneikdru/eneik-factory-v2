#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the guard's two acceptance-critical behaviours:
  * an injected blocked token makes the guard exit non-zero and report
    only path, line number and hash prefix;
  * a clean tree makes the guard exit zero and report how many files and
    hashes were compared.
"""

import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def sha256_hex(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.blocked_name = "blocked-entity-name-for-test"
        self.blocklist = self.root / "blocklist.json"
        self.blocklist.write_text(
            json.dumps({"blocked_hashes": [sha256_hex(self.blocked_name)]}),
            encoding="utf-8",
        )

    def tearDown(self):
        self.tmp.cleanup()

    def _run(self, scan_root):
        return subprocess.run(
            [
                sys.executable,
                str(GUARD),
                "--blocklist",
                str(self.blocklist),
                "--root",
                str(scan_root),
            ],
            capture_output=True,
            text=True,
        )

    def test_injected_token_fails_and_reports_only_hash_prefix(self):
        target = self.root / "leaky.txt"
        target.write_text(
            "clean line\n%s\n" % self.blocked_name, encoding="utf-8"
        )
        result = self._run(target)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("hash_prefix=", result.stdout)
        self.assertIn(sha256_hex(self.blocked_name)[:12], result.stdout)
        self.assertIn("leaky.txt", result.stdout)
        self.assertNotIn(self.blocked_name, result.stdout)
        self.assertNotIn(self.blocked_name, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self):
        target = self.root / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        result = self._run(target)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("scanned 1 files", result.stdout)
        self.assertIn("compared 1 blocked hashes", result.stdout)
        self.assertNotIn(self.blocked_name, result.stdout)

    def test_blocklist_rejects_plaintext_entries(self):
        self.blocklist.write_text(
            json.dumps({"blocked_hashes": [self.blocked_name]}),
            encoding="utf-8",
        )
        target = self.root / "clean.txt"
        target.write_text("clean\n", encoding="utf-8")
        result = self._run(target)
        self.assertEqual(result.returncode, 2)
        self.assertNotIn(self.blocked_name, result.stdout)


if __name__ == "__main__":
    unittest.main()
