#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria without ever committing a real
blocked name: the blocked token is generated inside the test, hashed, and
written to a temporary hash file. The plaintext never leaves the test.
"""

from __future__ import annotations

import hashlib
import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = Path(self._tmp.name)
        self.blocked_name = "injected-blocked-token-7f3a"
        self.blocked_digest = hashlib.sha256(
            self.blocked_name.encode("utf-8")
        ).hexdigest()
        self.hash_file = self.root / "blocked_hashes.txt"
        self.hash_file.write_text(self.blocked_digest + "\n", encoding="utf-8")

    def _run(self, *extra: str) -> tuple[int, str]:
        buf = io.StringIO()
        with redirect_stdout(buf):
            code = guard.main(
                [
                    "--hash-file",
                    str(self.hash_file),
                    "--root",
                    str(self.root),
                    *extra,
                ]
            )
        return code, buf.getvalue()

    def test_injected_token_is_detected_and_reported_blindly(self) -> None:
        surface = self.root / "src"
        surface.mkdir()
        target = surface / "leak.txt"
        target.write_text(
            "harmless line\n" f"prefix {self.blocked_name} suffix\n",
            encoding="utf-8",
        )

        code, output = self._run("--surface", "src")

        self.assertEqual(code, 1)
        self.assertIn(str(target), output)
        self.assertIn(":2:", output)
        self.assertIn(self.blocked_digest[: guard.HASH_PREFIX_LEN], output)
        # The guard must never print the plaintext blocked name.
        self.assertNotIn(self.blocked_name, output)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        surface = self.root / "src"
        surface.mkdir()
        (surface / "clean.txt").write_text(
            "nothing to see here\n", encoding="utf-8"
        )

        code, output = self._run("--surface", "src")

        self.assertEqual(code, 0)
        self.assertIn("OK", output)
        self.assertIn("1 file(s) scanned", output)
        self.assertIn("hash(es) compared", output)
        self.assertNotIn(self.blocked_name, output)

    def test_single_implementation_covers_all_surfaces(self) -> None:
        for name in ("src", "prompts", "logs", "context"):
            directory = self.root / name
            directory.mkdir()
            (directory / "artifact.txt").write_text(
                f"{self.blocked_name}\n", encoding="utf-8"
            )

        code, output = self._run()

        self.assertEqual(code, 1)
        for name in ("src", "prompts", "logs", "context"):
            self.assertIn(str(self.root / name / "artifact.txt"), output)
        self.assertNotIn(self.blocked_name, output)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source = Path(guard.__file__).read_text(encoding="utf-8")
        self.assertNotIn(self.blocked_name, source)


if __name__ == "__main__":
    unittest.main()
