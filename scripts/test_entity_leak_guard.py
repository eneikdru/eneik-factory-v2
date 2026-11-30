#!/usr/bin/env python3
"""Acceptance tests for the blind SHA-256 leak guard.

Each test falsifies one acceptance criterion from the Access Guard slice:
  * injected blocked token -> non-zero exit, report limited to path/line/hash
  * clean tree -> zero exit, report states files and hashes compared
  * guard source, stdout and log output never contain a plaintext name
  * one implementation covers code, prompts, logs and context bundles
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

SALT = "test-salt-not-a-real-secret"
BLOCKED_NAME = "Zephyrion Quux"


def blocked_digest(name: str = BLOCKED_NAME, salt: str = SALT) -> str:
    return guard.sha256_hex(name, salt)


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_main(argv):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


class LeakGuardAcceptanceTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, relative: str, content: str) -> str:
        path = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_injected_token_exits_non_zero_and_reports_only_hashes(self) -> None:
        self._write("src/app.py", "value = 1\nname = '%s'\n" % BLOCKED_NAME)
        registry = write_registry(self.root, [blocked_digest()])

        code, out, err = run_main(
            ["--root", self.root, "--registry", registry, "--salt", SALT]
        )

        self.assertEqual(code, 1, err)
        self.assertIn("LEAK", out)
        self.assertIn("src/app.py:2", out)
        self.assertIn(blocked_digest()[: guard.HASH_PREFIX_LEN], out)
        self.assertNotIn(BLOCKED_NAME, out)
        self.assertNotIn(BLOCKED_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/app.py", "value = 1\n")
        self._write("docs/notes.md", "nothing to see\n")
        registry = write_registry(self.root, [blocked_digest()])

        code, out, err = run_main(
            ["--root", self.root, "--registry", registry, "--salt", SALT]
        )

        self.assertEqual(code, 0, err)
        self.assertIn("result: CLEAN", out)
        self.assertIn("across 2 files", out)
        self.assertIn("against 1 blocked hashes", out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_all_surfaces_covered_by_one_implementation(self) -> None:
        self._write("src/app.py", "name = '%s'\n" % BLOCKED_NAME)
        self._write("prompts/agent.prompt", "name = '%s'\n" % BLOCKED_NAME)
        self._write("logs/run.log", "name = '%s'\n" % BLOCKED_NAME)
        self._write("context/bundle.json", '{"name": "%s"}\n' % BLOCKED_NAME)
        registry = write_registry(self.root, [blocked_digest()])

        code, out, _ = run_main(
            ["--root", self.root, "--registry", registry, "--salt", SALT]
        )

        self.assertEqual(code, 1)
        for surface in ("src/app.py", "prompts/agent.prompt", "logs/run.log", "context/bundle.json"):
            self.assertIn(surface, out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_registry_rejects_plaintext_entries(self) -> None:
        registry = write_registry(self.root, [BLOCKED_NAME])
        code, _, err = run_main(
            ["--root", self.root, "--registry", registry, "--salt", SALT]
        )
        self.assertEqual(code, 2)
        self.assertIn("not a SHA-256 hex digest", err)
        self.assertNotIn(BLOCKED_NAME, err)

    def test_salt_changes_digest_so_unsalted_registry_does_not_match(self) -> None:
        self._write("src/app.py", "name = '%s'\n" % BLOCKED_NAME)
        registry = write_registry(self.root, [blocked_digest(salt="")])

        code, out, _ = run_main(
            ["--root", self.root, "--registry", registry, "--salt", SALT]
        )

        self.assertEqual(code, 0)
        self.assertIn("result: CLEAN", out)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source_path = os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py"
        )
        with open(source_path, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(BLOCKED_NAME, source)


if __name__ == "__main__":
    unittest.main()
