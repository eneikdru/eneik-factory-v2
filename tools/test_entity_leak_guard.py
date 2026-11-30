#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard."""

from __future__ import annotations

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402

SALT = "test-salt-fixed"
BLOCKED_NAME = "BlockedEntityAlpha"


def blocked_set() -> frozenset[str]:
    return frozenset({guard.digest_token(BLOCKED_NAME, SALT)})


class LeakGuardTests(unittest.TestCase):
    def _run(self, targets, blocked):
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = guard.run(targets, blocked, SALT)
        return code, out.getvalue(), err.getvalue()

    def test_detects_blocked_token_with_line_and_nonzero_exit(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "sample.txt"
            path.write_text("clean line\nvalue = " + BLOCKED_NAME + "\n", encoding="utf-8")
            code, out, _ = self._run([tmp], blocked_set())
        self.assertEqual(code, 1)
        self.assertIn("sample.txt:2", out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_clean_state_exits_zero_with_summary(self):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "ok.txt").write_text("nothing to see\n", encoding="utf-8")
            code, out, _ = self._run([tmp], blocked_set())
        self.assertEqual(code, 0)
        self.assertIn("scanned 1 artifact(s)", out)

    def test_missing_target_fails_loudly(self):
        code, _, err = self._run(["/nonexistent/path/xyz"], blocked_set())
        self.assertEqual(code, 2)
        self.assertIn("does not exist", err)

    def test_blocklist_contains_only_digests(self):
        for entry in guard.BLOCKED_DIGESTS:
            self.assertRegex(entry, r"^[0-9a-f]{64}$")

    def test_digest_is_deterministic_for_fixed_salt(self):
        self.assertEqual(
            guard.digest_token(BLOCKED_NAME, SALT),
            guard.digest_token(BLOCKED_NAME, SALT),
        )


if __name__ == "__main__":
    unittest.main()
