#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard.

All nondeterminism is removed: the salt is injected explicitly and the
blocklist is built in-test from a fixed salt, so outcomes are reproducible.
"""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

TOOL_DIR = Path(__file__).resolve().parent
GUARD = TOOL_DIR / "entity_leak_guard.py"

FIXED_SALT = "test-salt-fixed"
BLOCKED_TOKEN = "BlockedEntityName"


def _digest(token: str, salt: str) -> str:
    import hashlib

    return hashlib.sha256(f"{salt}:{token}".encode("utf-8")).hexdigest()


def _write_blocklist(path: Path, tokens, salt: str) -> None:
    payload = {"salt": salt, "digests": [_digest(t, salt) for t in tokens]}
    path.write_text(json.dumps(payload), encoding="utf-8")


def _run(args, cwd=None):
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        cwd=cwd,
    )


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.blocklist = self.tmp / "blocklist.json"
        _write_blocklist(self.blocklist, [BLOCKED_TOKEN], FIXED_SALT)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_reports_file_and_line_and_exits_nonzero(self) -> None:
        target = self.tmp / "leaky.txt"
        target.write_text(f"clean line\nthis line has {BLOCKED_TOKEN} inside\n", encoding="utf-8")
        result = _run(["--blocklist", str(self.blocklist), "--salt", FIXED_SALT, str(target)])
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn(str(target), result.stderr)
        self.assertIn(":2", result.stderr)

    def test_clean_state_exits_zero_with_summary(self) -> None:
        target = self.tmp / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        result = _run(["--blocklist", str(self.blocklist), "--salt", FIXED_SALT, str(target)])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("scanned 1 artifact(s)", result.stdout)

    def test_missing_target_fails_loudly(self) -> None:
        missing = self.tmp / "does-not-exist"
        result = _run(["--blocklist", str(self.blocklist), "--salt", FIXED_SALT, str(missing)])
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn("does not exist", result.stderr)

    def test_guard_source_and_blocklist_contain_no_plaintext(self) -> None:
        for path in (GUARD, TOOL_DIR / "entity_blocklist.json"):
            text = path.read_text(encoding="utf-8")
            self.assertNotIn(BLOCKED_TOKEN, text, f"plaintext blocked name leaked into {path}")


if __name__ == "__main__":
    unittest.main()
