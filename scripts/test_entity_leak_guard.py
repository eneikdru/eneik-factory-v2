#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately make the guard fail so that its failure mode is
proven, not merely assumed. Each test seeds a temporary tree, drives the real
CLI entry point (``main``) and asserts on the exit code and the emitted
report. No test depends on a plaintext blocked name existing anywhere inside
the repository: the blocked token is generated inside the test, hashed, and
written only as a digest into a temporary registry.

Run with:
    python3 -m unittest discover -s scripts -p 'test_*.py' -v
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


# A token that exists only inside this test process. It is never written to
# the repository in plaintext; only its SHA-256 digest reaches a temp file.
INJECTED_TOKEN = "Zq7FalsificationToken9X"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def _write_registry(path: str, digests) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class LeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must and passes when nothing is wrong."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _run(self, *extra):
        """Invoke the guard CLI in-process and capture stdout/stderr."""

        argv = ["--root", self.root, "--registry", self.registry, *extra]
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = guard.main(argv)
        return code, out.getvalue(), err.getvalue()

    def test_injected_blocked_token_is_detected_and_reported_without_plaintext(self):
        """A seeded leak yields exit 1 and a report naming only hash and path."""

        digest = guard.sha256_hex(INJECTED_TOKEN)
        _write_registry(self.registry, [digest])
        leaking_file = os.path.join(self.root, "src", "leaking.py")
        _write(leaking_file, "value = '%s'\n" % INJECTED_TOKEN)

        code, out, _err = self._run()

        self.assertEqual(code, 1, "guard must return non-zero on a seeded leak")
        self.assertIn(digest[: guard.HASH_PREFIX_LEN], out)
        self.assertIn("leaking.py", out)
        self.assertNotIn(INJECTED_TOKEN, out, "report must never print plaintext")
        self.assertIn("LEAK DETECTED", out)

    def test_clean_tree_passes_with_zero_matches(self):
        """A tree with no blocked token yields exit 0 and a clean report."""

        digest = guard.sha256_hex(INJECTED_TOKEN)
        _write_registry(self.registry, [digest])
        _write(os.path.join(self.root, "src", "clean.py"), "value = 'harmless'\n")

        code, out, _err = self._run()

        self.assertEqual(code, 0, "guard must return zero on a clean tree")
        self.assertIn("result: CLEAN", out)
        self.assertNotIn("LEAK ", out)

    def test_json_report_carries_no_plaintext(self):
        """The machine-readable report is hash-only as well."""

        digest = guard.sha256_hex(INJECTED_TOKEN)
        _write_registry(self.registry, [digest])
        _write(os.path.join(self.root, "notes.md"), "token %s here\n" % INJECTED_TOKEN)

        code, out, _err = self._run("--json")

        self.assertEqual(code, 1)
        payload = json.loads(out)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(match["hash_prefix"], digest[: guard.HASH_PREFIX_LEN])
        self.assertTrue(match["path"].endswith("notes.md"))
        self.assertNotIn(INJECTED_TOKEN, out)

    def test_registry_rejects_plaintext_entry(self):
        """A registry holding a plaintext name is refused with exit code 2."""

        _write_registry(self.registry, [INJECTED_TOKEN])
        _write(os.path.join(self.root, "src", "clean.py"), "value = 'harmless'\n")

        code, out, err = self._run()

        self.assertEqual(code, 2, "a plaintext registry entry must be a config error")
        self.assertIn("not a SHA-256 hex digest", err)
        self.assertNotIn(INJECTED_TOKEN, out)

    def test_missing_registry_is_a_config_error(self):
        """A missing registry is a usage error, not a silent pass."""

        _write(os.path.join(self.root, "src", "clean.py"), "value = 'harmless'\n")

        code, _out, err = self._run()

        self.assertEqual(code, 2)
        self.assertIn("registry not found", err)

    def test_skipped_directories_are_not_scanned(self):
        """A blocked token under a skipped directory does not trip the gate."""

        digest = guard.sha256_hex(INJECTED_TOKEN)
        _write_registry(self.registry, [digest])
        _write(os.path.join(self.root, "node_modules", "dep.js"), INJECTED_TOKEN)

        code, out, _err = self._run()

        self.assertEqual(code, 0)
        self.assertIn("result: CLEAN", out)


if __name__ == "__main__":
    unittest.main()
