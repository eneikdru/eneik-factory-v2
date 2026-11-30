#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Proves:
  * an injected blocked token is caught and the guard exits non-zero;
  * the report contains only path, line and hash prefix - never plaintext;
  * a clean tree exits zero and reports files/hashes compared.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

GUARD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def _run(self, hashes, targets):
        with tempfile.TemporaryDirectory() as tmp:
            hashes_path = os.path.join(tmp, "blocked_hashes.json")
            with open(hashes_path, "w", encoding="utf-8") as handle:
                json.dump({"hashes": hashes}, handle)
            cmd = [sys.executable, GUARD, "--hashes", hashes_path]
            for target in targets:
                cmd.extend(["--target", target])
            return subprocess.run(cmd, capture_output=True, text=True, check=False)

    def test_injected_blocked_token_is_caught(self):
        secret = "injected-blocked-token-xyz"
        with tempfile.TemporaryDirectory() as tmp:
            artefact = os.path.join(tmp, "artefact.txt")
            with open(artefact, "w", encoding="utf-8") as handle:
                handle.write("clean line\n")
                handle.write(f"prefix {secret} suffix\n")
            result = self._run([sha256_hex(secret)], [tmp])

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn(sha256_hex(secret)[:12], result.stdout)
        self.assertIn("artefact.txt:2", result.stdout)
        self.assertNotIn(secret, result.stdout)
        self.assertNotIn(secret, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self):
        with tempfile.TemporaryDirectory() as tmp:
            artefact = os.path.join(tmp, "clean.txt")
            with open(artefact, "w", encoding="utf-8") as handle:
                handle.write("nothing to see here\n")
            result = self._run([sha256_hex("absent-token")], [tmp])

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("1 file(s) scanned", result.stdout)
        self.assertIn("hash(es) compared", result.stdout)

    def test_plaintext_entries_are_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            artefact = os.path.join(tmp, "clean.txt")
            with open(artefact, "w", encoding="utf-8") as handle:
                handle.write("clean\n")
            result = self._run(["not-a-sha256-digest"], [tmp])

        self.assertEqual(result.returncode, 2)
        self.assertIn("configuration error", result.stderr)


if __name__ == "__main__":
    unittest.main()
