#!/usr/bin/env python3
"""Falsification and regression tests for scripts/entity_leak_guard.py.

BARCAN-TAG-06 doctrine: a green run on a clean tree is not evidence that the
gate works. Every test here actively tries to falsify the guard by injecting a
blocked token into a throw-away fixture and asserting the guard fails.

Invariants under test:
  * A blocked token injected into a fixture yields a non-zero exit code.
  * The report names only the hash prefix and the file path - never plaintext.
  * A registry containing a plaintext entry is rejected (exit code 2).
  * A clean tree yields exit code 0.

No plaintext blocked name is ever written into the repository: every fixture
lives under tempfile.mkdtemp() and is removed in tearDown.
"""

from __future__ import annotations

import json
import os
import shutil
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A synthetic token that exists only inside this test file and inside
# temporary fixtures. It is not a real blocked name; it is hashed at runtime
# so the plaintext never appears in the committed registry.
INJECTED_TOKEN = "zzq-injected-blocked-token-91fbd29e"


class GuardFixtureTestCase(unittest.TestCase):
    """Base case that builds an isolated tree + registry per test."""

    def setUp(self) -> None:
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-test-")
        self.root = os.path.join(self.tmpdir, "tree")
        os.makedirs(self.root, exist_ok=True)
        self.registry_path = os.path.join(self.tmpdir, "blocked_hashes.json")

    def tearDown(self) -> None:
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def write_registry(self, digests) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)

    def write_file(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path


class HashComparisonFalsificationTest(GuardFixtureTestCase):
    """AC1: injected blocked token -> non-zero result, hash-only report."""

    def test_injected_blocked_token_is_detected(self) -> None:
        self.write_registry([guard.sha256_hex(INJECTED_TOKEN)])
        self.write_file("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)

        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )

        self.assertEqual(exit_code, 1, "guard must fail when a blocked token leaks")

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        self.write_registry([guard.sha256_hex(INJECTED_TOKEN)])
        leaky_path = self.write_file("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, leaky_path)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])

        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered, "report must never print plaintext")
        self.assertIn(match.hash_prefix, rendered)
        self.assertIn(leaky_path, rendered)

    def test_clean_tree_returns_zero(self) -> None:
        self.write_registry([guard.sha256_hex(INJECTED_TOKEN)])
        self.write_file("src/clean.py", "value = 'nothing to see here'\n")

        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )

        self.assertEqual(exit_code, 0)

    def test_adjacent_token_pair_is_matched(self) -> None:
        """A blocked name containing a space must still be caught."""
        spaced = "alpha beta"
        self.write_registry([guard.sha256_hex(spaced)])
        self.write_file("src/leaky.py", "x = 'alpha beta'\n")

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)

        self.assertTrue(report.leaked)


class RegistryValidationTest(GuardFixtureTestCase):
    """AC1: registry code validation rejects plaintext entries."""

    def test_plaintext_entry_is_rejected(self) -> None:
        self.write_registry([INJECTED_TOKEN])

        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(self.registry_path)

    def test_plaintext_entry_yields_usage_error_exit_code(self) -> None:
        self.write_registry([INJECTED_TOKEN])
        self.write_file("src/clean.py", "value = 1\n")

        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )

        self.assertEqual(exit_code, 2)

    def test_missing_registry_yields_usage_error_exit_code(self) -> None:
        exit_code = guard.main(
            [
                "--root",
                self.root,
                "--registry",
                os.path.join(self.tmpdir, "absent.json"),
                "--quiet",
            ]
        )

        self.assertEqual(exit_code, 2)

    def test_valid_digest_is_accepted(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        self.write_registry([digest.upper()])

        loaded = guard.load_blocked_hashes(self.registry_path)

        self.assertEqual(loaded, {digest})


if __name__ == "__main__":
    unittest.main()
