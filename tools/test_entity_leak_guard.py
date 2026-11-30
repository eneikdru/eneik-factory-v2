#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

Run with: python3 -m unittest tools/test_entity_leak_guard.py -v
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
GUARD = TOOLS_DIR / "entity_leak_guard.py"
DIGEST = TOOLS_DIR / "entity_leak_digest.py"

FIXED_SALT = "test-salt-fixed-seed"


def run_guard(*args: str, salt: str = FIXED_SALT) -> subprocess.CompletedProcess:
    env = dict(os.environ)
    env["ENTITY_LEAK_GUARD_SALT"] = salt
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        env=env,
    )


def make_blocklist(directory: Path, names: list[str]) -> Path:
    env = dict(os.environ)
    env["ENTITY_LEAK_GUARD_SALT"] = FIXED_SALT
    result = subprocess.run(
        [sys.executable, str(DIGEST), *names],
        capture_output=True,
        text=True,
        env=env,
        check=True,
    )
    blocklist = directory / "blocklist.txt"
    blocklist.write_text(result.stdout, encoding="utf-8")
    return blocklist


class LeakGuardTests(unittest.TestCase):
    def test_detects_injected_token_and_reports_line(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = make_blocklist(root, ["BlockedEntity"])
            target = root / "sample.txt"
            target.write_text("clean line\nthis has BlockedEntity inside\n", encoding="utf-8")

            result = run_guard("--blocklist", str(blocklist), str(target))

            self.assertEqual(result.returncode, 1, result.stderr)
            self.assertIn(f"{target}:2", result.stderr)
            self.assertIn("FAIL", result.stderr)

    def test_clean_repository_state_exits_zero_with_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = make_blocklist(root, ["BlockedEntity"])
            target = root / "clean.txt"
            target.write_text("nothing to see here\n", encoding="utf-8")

            result = run_guard("--blocklist", str(blocklist), str(target))

            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("scanned 1 artifact(s)", result.stdout)
            self.assertIn("no leaks detected", result.stdout)

    def test_missing_target_fails_loudly(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = make_blocklist(root, ["BlockedEntity"])
            missing = root / "does-not-exist"

            result = run_guard("--blocklist", str(blocklist), str(missing))

            self.assertEqual(result.returncode, 2, result.stderr)
            self.assertIn("does not exist", result.stderr)

    def test_guard_source_and_blocklist_contain_no_plaintext_names(self) -> None:
        plaintext = "BlockedEntity"
        for path in (GUARD, TOOLS_DIR / "entity_leak_blocklist.txt"):
            text = path.read_text(encoding="utf-8")
            self.assertNotIn(plaintext, text, f"plaintext leaked into {path}")

    def test_malformed_blocklist_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = root / "bad.txt"
            blocklist.write_text("not-a-digest\n", encoding="utf-8")
            target = root / "clean.txt"
            target.write_text("clean\n", encoding="utf-8")

            result = run_guard("--blocklist", str(blocklist), str(target))

            self.assertEqual(result.returncode, 2, result.stderr)
            self.assertIn("expected a 64-char lowercase hex digest", result.stderr)


if __name__ == "__main__":
    unittest.main()
