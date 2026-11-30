#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
GUARD = HERE / "entity_leak_guard.py"
SALT = "test-salt-fixed-seed"


def run_guard(targets, blocklist, salt=SALT):
    return subprocess.run(
        [sys.executable, str(GUARD), "--salt", salt, "--blocklist", str(blocklist), *map(str, targets)],
        capture_output=True,
        text=True,
    )


def write_blocklist(path: Path, digests):
    path.write_text(json.dumps({"digests": digests}), encoding="utf-8")


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def _digest(self, token: str) -> str:
        import hashlib
        return hashlib.sha256((SALT + token).encode("utf-8")).hexdigest()

    def test_detects_injected_token(self):
        blocked = self._digest("BlockedEntity")
        blocklist = self.root / "blocklist.json"
        write_blocklist(blocklist, [blocked])
        target = self.root / "leak.txt"
        target.write_text("clean line\nthis has BlockedEntity inside\n", encoding="utf-8")
        result = run_guard([target], blocklist)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("leak.txt:2", result.stdout)

    def test_clean_repo_exits_zero_with_summary(self):
        blocklist = self.root / "blocklist.json"
        write_blocklist(blocklist, [self._digest("BlockedEntity")])
        target = self.root / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        result = run_guard([target], blocklist)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("scanned 1 artifact", result.stdout)

    def test_missing_target_fails_loudly(self):
        blocklist = self.root / "blocklist.json"
        write_blocklist(blocklist, [])
        missing = self.root / "does-not-exist"
        result = run_guard([missing], blocklist)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("does not exist", result.stderr)

    def test_guard_source_has_no_plaintext_blocked_names(self):
        source = GUARD.read_text(encoding="utf-8")
        blocklist = (HERE / "entity_leak_blocklist.json").read_text(encoding="utf-8")
        for name in ("BlockedEntity",):
            self.assertNotIn(name, source)
            self.assertNotIn(name, blocklist)


if __name__ == "__main__":
    unittest.main()
