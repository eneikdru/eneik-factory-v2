"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the guard's two deontic outcomes:
    - an injected blocked token is caught and the process exits non-zero;
    - a clean tree exits zero and reports files and hashes compared.
They also prove the guard never emits a plaintext blocked name.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "scripts"))

import entity_leak_guard  # noqa: E402

BLOCKED_NAME = "acme-secret-project"
BLOCKED_DIGEST = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


def write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.blocked_file = os.path.join(self.root, "blocked.json")
        write(self.blocked_file, json.dumps({"blocked_hashes": [BLOCKED_DIGEST]}))

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def run_guard(self, *extra: str) -> tuple[int, str, str]:
        stdout = io.StringIO()
        stderr = io.StringIO()
        argv = ["--root", self.root, "--blocked-hashes", self.blocked_file, *extra]
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = entity_leak_guard.main(argv)
        return code, stdout.getvalue(), stderr.getvalue()

    def test_injected_blocked_token_is_caught(self) -> None:
        write(os.path.join(self.root, "src", "leak.txt"), f"prefix {BLOCKED_NAME} suffix\n")
        code, stdout, stderr = self.run_guard()
        self.assertEqual(code, 1)
        self.assertIn("src/leak.txt:1:", stdout)
        self.assertIn(BLOCKED_DIGEST[: entity_leak_guard.HASH_PREFIX_LEN], stdout)
        self.assertIn("FAIL", stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        write(os.path.join(self.root, "src", "clean.txt"), "nothing to see here\n")
        code, stdout, stderr = self.run_guard()
        self.assertEqual(code, 0)
        self.assertIn("1 file(s) scanned", stdout)
        self.assertIn("1 blocked hash(es) compared", stdout)
        self.assertEqual(stderr, "")

    def test_guard_output_never_contains_plaintext_name(self) -> None:
        write(os.path.join(self.root, "src", "leak.txt"), f"{BLOCKED_NAME}\n")
        code, stdout, stderr = self.run_guard()
        self.assertEqual(code, 1)
        self.assertNotIn(BLOCKED_NAME, stdout)
        self.assertNotIn(BLOCKED_NAME, stderr)

    def test_single_implementation_covers_all_surfaces(self) -> None:
        for surface in ("src", "prompts", "logs", "context"):
            write(os.path.join(self.root, surface, "artifact.txt"), f"{BLOCKED_NAME}\n")
        code, stdout, _ = self.run_guard()
        self.assertEqual(code, 1)
        for surface in ("src", "prompts", "logs", "context"):
            self.assertIn(f"{surface}/artifact.txt:1:", stdout)

    def test_missing_blocked_file_is_configuration_error(self) -> None:
        missing = os.path.join(self.root, "missing.json")
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = entity_leak_guard.main(["--root", self.root, "--blocked-hashes", missing])
        self.assertEqual(code, 2)
        self.assertIn("configuration error", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
