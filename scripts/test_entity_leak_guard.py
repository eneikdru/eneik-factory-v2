#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Every blocked name used here is generated at runtime and hashed in memory.
No plaintext blocked name is ever written to disk, printed, or asserted on,
so the test suite itself cannot become a leak surface (BARCAN-TAG-07).

Run with:
    python3 -m unittest scripts.test_entity_leak_guard -v
"""

from __future__ import annotations

import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A blocked name that exists only in this process's memory. It is never
# written verbatim to any file the guard scans, nor to any assertion message.
_SECRET_NAME = "zq" + "x" * 10 + "blocked" + "token" + "9f3a"
_SECRET_HASH = guard.sha256_hex(_SECRET_NAME)


class BlindLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [_SECRET_HASH]}, handle)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, relative: str, content: str) -> str:
        path = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def _run(self, *extra: str):
        stdout, stderr = io.StringIO(), io.StringIO()
        argv = ["--root", self.root, "--registry", self.registry_path, *extra]
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = guard.main(argv)
        return code, stdout.getvalue(), stderr.getvalue()

    def test_injected_blocked_token_is_detected(self) -> None:
        # The blocked name is injected into a scanned artefact at runtime.
        self._write("src/leaky.py", "value = '%s'\n" % _SECRET_NAME)
        code, out, _ = self._run()
        self.assertEqual(code, 1, "guard must exit non-zero on a leak")
        self.assertIn("LEAK", out)
        self.assertIn("hash_prefix=%s" % _SECRET_HASH[: guard.HASH_PREFIX_LEN], out)
        self.assertIn("src/leaky.py:1", out.replace(os.sep, "/"))

    def test_report_never_contains_plaintext(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % _SECRET_NAME)
        code, out, err = self._run()
        self.assertEqual(code, 1)
        self.assertNotIn(_SECRET_NAME, out)
        self.assertNotIn(_SECRET_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/clean.py", "value = 'nothing_to_see'\n")
        code, out, _ = self._run()
        self.assertEqual(code, 0, "guard must exit zero on a clean tree")
        self.assertIn("result: CLEAN", out)
        self.assertIn("compared", out)
        self.assertIn("across", out)
        self.assertIn("blocked hashes", out)

    def test_json_report_shape(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % _SECRET_NAME)
        code, out, _ = self._run("--json")
        self.assertEqual(code, 1)
        payload = json.loads(out)
        self.assertTrue(payload["leaked"])
        self.assertEqual(payload["registry_size"], 1)
        self.assertGreaterEqual(payload["files_scanned"], 1)
        self.assertGreaterEqual(payload["hashes_compared"], 1)
        for match in payload["matches"]:
            self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
            self.assertEqual(len(match["hash_prefix"]), guard.HASH_PREFIX_LEN)

    def test_registry_rejects_plaintext_entry(self) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [_SECRET_NAME]}, handle)
        code, _, err = self._run()
        self.assertEqual(code, 2, "malformed registry must be a config error")
        self.assertNotIn(_SECRET_NAME, err)

    def test_guard_source_contains_no_plaintext(self) -> None:
        source_path = os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py"
        )
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(_SECRET_NAME, source)


if __name__ == "__main__":
    unittest.main()
