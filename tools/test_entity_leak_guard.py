#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
GUARD = TOOLS / "entity_leak_guard.py"

sys.path.insert(0, str(TOOLS))
from entity_leak_guard import digest_token  # noqa: E402

SALT = "eneik-entity-leak-guard-v1"
BLOCKED = "blocked-entity-name"


def _write_blocklist(directory: Path, names: list[str]) -> Path:
    path = directory / "blocklist.json"
    path.write_text(
        json.dumps({"digests": [digest_token(n, SALT) for n in names]}),
        encoding="utf-8",
    )
    return path


def _run(blocklist: Path, *targets: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD), "--blocklist", str(blocklist), "--scan", *map(str, targets)],
        capture_output=True,
        text=True,
    )


class EntityLeakGuardTest(unittest.TestCase):
    def test_detects_injected_token_and_reports_line(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root, [BLOCKED])
            target = root / "leaky.txt"
            target.write_text("clean line\n" + BLOCKED + "\n", encoding="utf-8")
            result = _run(blocklist, target)
            self.assertEqual(result.returncode, 1, result.stderr)
            self.assertIn("leaky.txt:2", result.stderr)

    def test_clean_scan_exits_zero_with_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root, [BLOCKED])
            target = root / "clean.txt"
            target.write_text("nothing to see here\n", encoding="utf-8")
            result = _run(blocklist, target)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("scanned 1 file(s)", result.stdout)

    def test_missing_target_fails_loudly(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root, [BLOCKED])
            result = _run(blocklist, root / "does-not-exist")
            self.assertEqual(result.returncode, 2)
            self.assertIn("does not exist", result.stderr)

    def test_plaintext_blocklist_entry_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = root / "blocklist.json"
            blocklist.write_text(json.dumps({"digests": [BLOCKED]}), encoding="utf-8")
            target = root / "clean.txt"
            target.write_text("clean\n", encoding="utf-8")
            result = _run(blocklist, target)
            self.assertEqual(result.returncode, 2)
            self.assertIn("plaintext forbidden", result.stderr)

    def test_guard_source_contains_no_plaintext_blocked_names(self) -> None:
        source = GUARD.read_text(encoding="utf-8")
        self.assertNotIn(BLOCKED, source)
        blocklist = json.loads((TOOLS / "entity_blocklist.json").read_text(encoding="utf-8"))
        for entry in blocklist["digests"]:
            self.assertRegex(entry, r"^[0-9a-f]{64}$")


if __name__ == "__main__":
    unittest.main()
