#!/usr/bin/env python3
"""Deterministic tests for the blind SHA-256 leak guard.

Run with:
    python -m unittest scripts.test_entity_leak_guard -v

The injected blocked token is a fixed literal so the test is reproducible;
the guard itself never sees it as plaintext, only its SHA-256 digest.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# Fixed injected token. The test knows it; the guard only ever sees its hash.
INJECTED_TOKEN = "injected-blocked-token-5b2d3caf"
INJECTED_HASH = hashlib.sha256(INJECTED_TOKEN.encode("utf-8")).hexdigest()


def _run_guard(root: str, hash_file: str, *extra: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--hashes", hash_file, *extra],
        capture_output=True,
        text=True,
        check=False,
    )


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.hash_file = os.path.join(self.root, "blocked_hashes.json")
        with open(self.hash_file, "w", encoding="utf-8") as handle:
            json.dump([INJECTED_HASH], handle)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, relative: str, content: str) -> str:
        absolute = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(absolute), exist_ok=True)
        with open(absolute, "w", encoding="utf-8") as handle:
            handle.write(content)
        return absolute

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/clean.py", "print('hello world')\n")
        result = _run_guard(self.root, self.hash_file, "--surface", "code=src")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("files_scanned=1", result.stdout)
        self.assertIn("hashes_compared=", result.stdout)
        self.assertIn("matches=0", result.stdout)

    def test_injected_token_exits_non_zero_and_reports_only_hash(self) -> None:
        self._write("src/leak.py", f"value = '{INJECTED_TOKEN}'\n")
        result = _run_guard(self.root, self.hash_file, "--surface", "code=src")
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("src/leak.py:1", result.stdout)
        self.assertIn(INJECTED_HASH[:12], result.stdout)
        # The guard must never print the plaintext blocked name.
        self.assertNotIn(INJECTED_TOKEN, result.stdout)
        self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_single_implementation_covers_all_surfaces(self) -> None:
        self._write("prompts/p.txt", f"{INJECTED_TOKEN}\n")
        self._write("logs/l.log", f"{INJECTED_TOKEN}\n")
        self._write("context/c.json", f"{{\"k\": \"{INJECTED_TOKEN}\"}}\n")
        result = _run_guard(
            self.root,
            self.hash_file,
            "--surface",
            "prompts=prompts",
            "--surface",
            "logs=logs",
            "--surface",
            "context=context",
        )
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("prompts/p.txt:1", result.stdout)
        self.assertIn("logs/l.log:1", result.stdout)
        self.assertIn("context/c.json:1", result.stdout)
        self.assertNotIn(INJECTED_TOKEN, result.stdout)

    def test_missing_hash_file_fails_closed(self) -> None:
        result = _run_guard(self.root, os.path.join(self.root, "nope.json"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("configuration error", result.stderr)

    def test_plaintext_entry_in_hash_file_is_rejected(self) -> None:
        with open(self.hash_file, "w", encoding="utf-8") as handle:
            json.dump([INJECTED_TOKEN], handle)
        result = _run_guard(self.root, self.hash_file)
        self.assertEqual(result.returncode, 2)
        self.assertNotIn(INJECTED_TOKEN, result.stderr)


if __name__ == "__main__":
    unittest.main()
