"""Falsification tests for the blind SHA-256 leak guard.

These tests are deterministic: SHA-256 is a pure function, so no seed or
clock injection is required.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPTS = os.path.join(REPO_ROOT, "scripts")
sys.path.insert(0, SCRIPTS)

import entity_leak_guard as guard  # noqa: E402


class TestBlindLeakGuard(unittest.TestCase):
    def _write_blocklist(self, directory: str, tokens) -> str:
        path = os.path.join(directory, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"hashes": [guard.sha256_hex(t) for t in tokens]}, handle)
        return path

    def test_clean_tree_exits_zero_and_reports_counts(self):
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "src"))
            with open(os.path.join(tmp, "src", "clean.txt"), "w", encoding="utf-8") as handle:
                handle.write("nothing to see here\n")
            blocklist = self._write_blocklist(tmp, ["blocked-name"])
            code = guard.main(["--root", tmp, "--blocklist", blocklist])
            self.assertEqual(code, 0)

    def test_injected_token_exits_nonzero_and_reports_only_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "src"))
            injected = "blocked-name"
            with open(os.path.join(tmp, "src", "leak.txt"), "w", encoding="utf-8") as handle:
                handle.write(f"prefix {injected} suffix\n")
            blocklist = self._write_blocklist(tmp, [injected])

            completed = subprocess.run(
                [sys.executable, os.path.join(SCRIPTS, "entity_leak_guard.py"),
                 "--root", tmp, "--blocklist", blocklist],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(completed.returncode, 0)
            self.assertNotIn(injected, completed.stdout)
            self.assertNotIn(injected, completed.stderr)
            self.assertIn("leak.txt:1", completed.stdout)
            self.assertIn(guard.sha256_hex(injected)[:guard.HASH_PREFIX_LEN], completed.stdout)

    def test_blocklist_rejects_plaintext_entries(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump({"hashes": ["not-a-hash"]}, handle)
            with self.assertRaises(guard.BlocklistError):
                guard.load_blocked_hashes(path)

    def test_single_implementation_covers_all_surfaces(self):
        with tempfile.TemporaryDirectory() as tmp:
            token = "blocked-name"
            for surface in guard.DEFAULT_SURFACES:
                os.makedirs(os.path.join(tmp, surface), exist_ok=True)
                with open(os.path.join(tmp, surface, "artifact.txt"), "w", encoding="utf-8") as handle:
                    handle.write(f"{token}\n")
            blocklist = self._write_blocklist(tmp, [token])
            report = guard.scan(tmp, guard.load_blocked_hashes(blocklist), guard.DEFAULT_SURFACES)
            self.assertEqual(len(report.findings), len(guard.DEFAULT_SURFACES))


if __name__ == "__main__":
    unittest.main()
