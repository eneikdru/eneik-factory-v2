#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the gate actually refuses a leak rather than merely
sitting next to one:

  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree makes the guard exit zero and state how many files and
    hashes were compared;
  * neither the guard's source, its stdout, nor its stderr ever contains the
    plaintext blocked name.

The blocked name used here is generated inside the test and never committed:
only its SHA-256 digest reaches the registry fixture.
"""

from __future__ import annotations

import contextlib
import io
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A synthetic name that exists only inside this test process. It is not a real
# entity name and is never written to the repository.
SYNTHETIC_BLOCKED_NAME = "Zq7SyntheticLeakProbeName"


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        self.digest = guard.sha256_hex(SYNTHETIC_BLOCKED_NAME)
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.digest]}, handle)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def _run(self, argv):
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = guard.main(argv)
        return code, stdout.getvalue(), stderr.getvalue()

    def test_injected_token_is_detected_and_reported_blindly(self) -> None:
        target = self._write(
            "src/leaky.py",
            "# harmless preamble\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        )

        code, out, err = self._run(
            ["--root", self.root, "--registry", self.registry_path]
        )

        self.assertEqual(code, 1, "guard must exit non-zero on a leak")
        self.assertIn("LEAK", out)
        self.assertIn(target, out)
        self.assertIn(":2", out)
        self.assertIn(self.digest[: guard.HASH_PREFIX_LEN], out)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, out)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/clean.py", "print('nothing to see')\n")

        code, out, err = self._run(
            ["--root", self.root, "--registry", self.registry_path]
        )

        self.assertEqual(code, 0, "guard must exit zero on a clean tree")
        self.assertIn("compared", out)
        self.assertIn("files", out)
        self.assertIn("result: CLEAN", out)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, out)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, err)

    def test_json_report_carries_no_plaintext(self) -> None:
        self._write("logs/run.log", "token=%s\n" % SYNTHETIC_BLOCKED_NAME)

        code, out, _ = self._run(
            ["--root", self.root, "--registry", self.registry_path, "--json"]
        )

        self.assertEqual(code, 1)
        payload = json.loads(out)
        self.assertTrue(payload["leaked"])
        self.assertGreaterEqual(payload["files_scanned"], 1)
        self.assertGreaterEqual(payload["hashes_compared"], 1)
        for match in payload["matches"]:
            self.assertEqual(
                set(match), {"path", "line", "hash_prefix"}
            )
            self.assertEqual(len(match["hash_prefix"]), guard.HASH_PREFIX_LEN)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, out)

    def test_registry_rejects_plaintext_entries(self) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [SYNTHETIC_BLOCKED_NAME]}, handle)

        code, out, err = self._run(
            ["--root", self.root, "--registry", self.registry_path]
        )

        self.assertEqual(code, 2, "a plaintext registry entry must be refused")
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, out)
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, err)

    def test_guard_source_contains_no_plaintext_probe(self) -> None:
        source_path = os.path.abspath(guard.__file__)
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(SYNTHETIC_BLOCKED_NAME, source)


if __name__ == "__main__":
    unittest.main()
