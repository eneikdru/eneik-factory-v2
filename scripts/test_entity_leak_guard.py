#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately try to break the guard rather than confirm it:

  * a blocked token injected into a fixture tree must produce a non-zero
    exit code and a report naming only the hash prefix and the file path;
  * the report must never contain the plaintext blocked name;
  * a clean tree must produce exit code 0;
  * a registry containing a plaintext entry must be rejected (exit 2).

Run with:
    python3 -m unittest scripts.test_entity_leak_guard -v
"""

from __future__ import annotations

import json
import os
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "Zaphod-Beeblebrox-42"


class LeakGuardFalsificationTest(unittest.TestCase):
    """Severe tests: each one tries to make the guard fail."""

    def setUp(self) -> None:
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-test-")
        self.registry_path = os.path.join(self.tmpdir, "blocked_hashes.json")
        self.tree_root = os.path.join(self.tmpdir, "tree")
        os.makedirs(self.tree_root)
        self._write_registry([guard.sha256_hex(BLOCKED_NAME)])

    def tearDown(self) -> None:
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _write_registry(self, digests) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def _write_tree_file(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tree_root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_is_detected_with_non_zero_exit(self) -> None:
        leaking = self._write_tree_file(
            "src/leaky.py",
            "# fixture\nvalue = '%s'\n" % BLOCKED_NAME,
        )

        exit_code = guard.main(
            ["--root", self.tree_root, "--registry", self.registry_path]
        )

        self.assertEqual(1, exit_code, "guard must fail when a blocked token leaks")
        self.assertTrue(os.path.isfile(leaking))

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        self._write_tree_file("src/leaky.py", "value = '%s'\n" % BLOCKED_NAME)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.tree_root, blocked)
        rendered = guard.format_report(report)
        payload = json.dumps(report.as_dict(), sort_keys=True)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertTrue(match.path.endswith("leaky.py"))
        self.assertEqual(
            guard.sha256_hex(BLOCKED_NAME)[: guard.HASH_PREFIX_LEN],
            match.hash_prefix,
        )
        self.assertNotIn(BLOCKED_NAME, rendered)
        self.assertNotIn(BLOCKED_NAME, payload)

    def test_clean_tree_passes_with_zero_exit(self) -> None:
        self._write_tree_file("src/clean.py", "value = 'nothing-to-see'\n")

        exit_code = guard.main(
            ["--root", self.tree_root, "--registry", self.registry_path]
        )

        self.assertEqual(0, exit_code, "clean tree must pass the gate")

    def test_registry_with_plaintext_entry_is_rejected(self) -> None:
        self._write_registry([BLOCKED_NAME])

        exit_code = guard.main(
            ["--root", self.tree_root, "--registry", self.registry_path]
        )

        self.assertEqual(2, exit_code, "plaintext registry must be a config error")

    def test_missing_registry_is_a_config_error(self) -> None:
        exit_code = guard.main(
            [
                "--root",
                self.tree_root,
                "--registry",
                os.path.join(self.tmpdir, "absent.json"),
            ]
        )

        self.assertEqual(2, exit_code)

    def test_blocked_token_split_across_adjacent_tokens_is_detected(self) -> None:
        # The guard hashes adjacent token pairs, so a name written with a
        # separator must still be caught without the guard knowing its shape.
        self._write_registry([guard.sha256_hex("Zaphod Beeblebrox")])
        self._write_tree_file("src/split.md", "Zaphod Beeblebrox\n")

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.tree_root, blocked)

        self.assertTrue(report.leaked)


if __name__ == "__main__":
    unittest.main()
