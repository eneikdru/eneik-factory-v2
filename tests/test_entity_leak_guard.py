"""Focused tests for the blind SHA-256 leak guard.

These tests prove the two acceptance-critical behaviours without ever
asserting on a plaintext blocked name in the guard's own output:

  * an injected blocked token makes the guard exit non-zero and report only
    path, line number and hash prefix;
  * a clean tree makes the guard exit zero and report how many files and
    hashes were compared.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def _write_registry(self, digests) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _run(self, *extra_args: str) -> subprocess.CompletedProcess:
        command = [
            sys.executable,
            GUARD,
            "--root",
            self.root,
            "--registry",
            self.registry,
            *extra_args,
        ]
        return subprocess.run(
            command,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_injected_blocked_token_exits_non_zero_and_reports_hash_only(self) -> None:
        blocked_name = "ZzqBlockedSentinelName"
        self._write_registry([sha256_hex(blocked_name)])
        self._write(
            "src/leaky.py",
            "first line\nsecond line mentions %s here\nthird line\n" % blocked_name,
        )

        result = self._run()

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("src/leaky.py", result.stdout)
        self.assertIn(":2", result.stdout)
        self.assertIn(sha256_hex(blocked_name)[:12], result.stdout)
        self.assertNotIn(blocked_name, result.stdout)
        self.assertNotIn(blocked_name, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write_registry([sha256_hex("ZzqBlockedSentinelName")])
        self._write("src/clean.py", "print('nothing to see here')\n")
        self._write("docs/notes.md", "# Notes\n\nAll clear.\n")

        result = self._run()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("compared", result.stdout)
        self.assertIn("2 files", result.stdout)
        self.assertIn("1 blocked hashes", result.stdout)

    def test_json_report_contains_no_plaintext(self) -> None:
        blocked_name = "ZzqBlockedSentinelName"
        self._write_registry([sha256_hex(blocked_name)])
        self._write("logs/run.log", "token=%s\n" % blocked_name)

        result = self._run("--json")

        self.assertEqual(result.returncode, 1, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(match["path"], "logs/run.log")
        self.assertEqual(match["line"], 1)
        self.assertEqual(match["hash_prefix"], sha256_hex(blocked_name)[:12])
        self.assertNotIn(blocked_name, result.stdout)

    def test_registry_rejects_plaintext_entries(self) -> None:
        self._write_registry(["ZzqBlockedSentinelName"])
        self._write("src/clean.py", "print('ok')\n")

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertNotIn("ZzqBlockedSentinelName", result.stdout)
        self.assertNotIn("ZzqBlockedSentinelName", result.stderr)


if __name__ == "__main__":
    unittest.main()
