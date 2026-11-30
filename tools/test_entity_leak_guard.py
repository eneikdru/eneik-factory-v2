#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard."""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.blocked_name = "blocked-entity-name"
        self.blocklist = self.root / "blocklist.json"
        self.blocklist.write_text(
            json.dumps({"blocked_names": [self.blocked_name]}), encoding="utf-8"
        )

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _run(self, *targets: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [
                sys.executable,
                str(GUARD),
                "--blocklist",
                str(self.blocklist),
                "--repo-root",
                str(self.root),
                *targets,
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_injected_blocked_token_exits_non_zero_and_reports_hash_only(self) -> None:
        leak = self.root / "leak.txt"
        leak.write_text(f"prefix {self.blocked_name} suffix\n", encoding="utf-8")

        result = self._run(str(leak))

        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("leak.txt:1", result.stdout)
        self.assertIn(sha256_hex(self.blocked_name)[:12], result.stdout)
        self.assertNotIn(self.blocked_name, result.stdout)
        self.assertNotIn(self.blocked_name, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        clean = self.root / "clean.txt"
        clean.write_text("nothing to see here\n", encoding="utf-8")

        result = self._run(str(clean))

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("compared", result.stdout)
        self.assertIn("files", result.stdout)
        self.assertNotIn(self.blocked_name, result.stdout)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source = GUARD.read_text(encoding="utf-8")
        self.assertNotIn(self.blocked_name, source)


if __name__ == "__main__":
    unittest.main()
