#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard scanner.

These tests prove the acceptance criteria:
  * an injected blocked token makes the guard exit non-zero and report only
    path, line and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were
    compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name.
"""

from __future__ import annotations

import hashlib
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "acme-secret-project"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.blocked_file = self.root / "blocked.json"
        self.blocked_file.write_text(json.dumps([BLOCKED_HASH]), encoding="utf-8")

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _run(self, *extra: str) -> tuple[int, str, str]:
        stdout = io.StringIO()
        stderr = io.StringIO()
        argv = [
            "--root",
            str(self.root),
            "--blocked-hashes",
            str(self.blocked_file),
            *extra,
        ]
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = guard.main(argv)
        return code, stdout.getvalue(), stderr.getvalue()

    def test_injected_token_exits_non_zero_and_reports_hash_only(self) -> None:
        target = self.root / "src" / "leak.txt"
        target.parent.mkdir(parents=True)
        target.write_text(f"prefix {BLOCKED_NAME} suffix\n", encoding="utf-8")

        code, out, err = self._run()

        self.assertEqual(code, 1, msg=err)
        self.assertIn("src/leak.txt:1", out)
        self.assertIn(BLOCKED_HASH[: guard.HASH_PREFIX_LEN], out)
        self.assertNotIn(BLOCKED_NAME, out)
        self.assertNotIn(BLOCKED_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        target = self.root / "src" / "clean.txt"
        target.parent.mkdir(parents=True)
        target.write_text("nothing to see here\n", encoding="utf-8")

        code, out, err = self._run()

        self.assertEqual(code, 0, msg=err)
        self.assertIn("1 files scanned", out)
        self.assertIn("hashes compared", out)
        self.assertIn("0 matches", out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_all_surfaces_use_single_implementation(self) -> None:
        for surface in ("src", "prompts", "logs", "context-bundles"):
            target = self.root / surface / "leak.txt"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(f"{BLOCKED_NAME}\n", encoding="utf-8")

        code, out, _ = self._run()

        self.assertEqual(code, 1)
        for surface in ("src", "prompts", "logs", "context-bundles"):
            self.assertIn(f"{surface}/leak.txt:1", out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source = Path(guard.__file__).read_text(encoding="utf-8")
        self.assertNotIn(BLOCKED_NAME, source)

    def test_plaintext_blocked_input_is_hashed_and_not_echoed(self) -> None:
        self.blocked_file.write_text(json.dumps([BLOCKED_NAME]), encoding="utf-8")
        target = self.root / "src" / "leak.txt"
        target.parent.mkdir(parents=True)
        target.write_text(f"{BLOCKED_NAME}\n", encoding="utf-8")

        code, out, err = self._run()

        self.assertEqual(code, 1, msg=err)
        self.assertNotIn(BLOCKED_NAME, out)
        self.assertNotIn(BLOCKED_NAME, err)


if __name__ == "__main__":
    unittest.main()
