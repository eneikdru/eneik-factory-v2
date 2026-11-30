#!/usr/bin/env python3
"""Self-tests for the blind SHA-256 leak guard."""

from __future__ import annotations

import io
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

import entity_leak_guard as guard


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.salt = "test-salt"
        self.blocked_token = "BlockedEntityName"
        self.blocked_digest = guard.digest_token(self.blocked_token, self.salt)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _run(self, targets, blocked):
        out, err = io.StringIO(), io.StringIO()
        original = guard.BLOCKED_DIGESTS
        guard.BLOCKED_DIGESTS = blocked
        try:
            with redirect_stdout(out), redirect_stderr(err):
                code = guard.main([*map(str, targets), "--salt", self.salt])
        finally:
            guard.BLOCKED_DIGESTS = original
        return code, out.getvalue(), err.getvalue()

    def test_detects_blocked_token_with_line(self) -> None:
        target = self.root / "leak.txt"
        target.write_text("clean line\nconst x = BlockedEntityName;\n", encoding="utf-8")
        code, _, err = self._run([target], frozenset({self.blocked_digest}))
        self.assertEqual(code, 1)
        self.assertIn("leak.txt:2", err)

    def test_clean_scan_reports_summary(self) -> None:
        target = self.root / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        code, out, _ = self._run([target], frozenset({self.blocked_digest}))
        self.assertEqual(code, 0)
        self.assertIn("scanned 1 artifact", out)

    def test_missing_target_fails_loudly(self) -> None:
        missing = self.root / "does-not-exist"
        code, _, err = self._run([missing], frozenset({self.blocked_digest}))
        self.assertEqual(code, 2)
        self.assertIn("does not exist", err)

    def test_blocklist_contains_only_digests(self) -> None:
        for entry in guard.BLOCKED_DIGESTS:
            self.assertRegex(entry, r"^[0-9a-f]{64}$")

    def test_digest_is_salted(self) -> None:
        self.assertNotEqual(
            guard.digest_token(self.blocked_token, "salt-a"),
            guard.digest_token(self.blocked_token, "salt-b"),
        )


if __name__ == "__main__":
    unittest.main()
