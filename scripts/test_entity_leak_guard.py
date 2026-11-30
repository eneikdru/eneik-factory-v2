#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Popper D008: a guard is only proven when it is shown to FAIL on a leaking
input. These tests deliberately inject a blocked token into a temporary tree
and assert the guard reports a leak and returns a non-zero exit code.

The blocked name is never written to the repository: the digest is computed
at test time from a synthetic token, and the token itself is generated in
the test process only.
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticBlockedToken9X"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class LeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must, not only passes when clean."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        self.digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.digest]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_clean_tree_returns_zero(self) -> None:
        _write(os.path.join(self.root, "src", "clean.py"), "print('hello')\n")
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(0, exit_code, "clean tree must pass the gate")

    def test_injected_blocked_token_returns_non_zero(self) -> None:
        _write(
            os.path.join(self.root, "src", "leaky.py"),
            "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
        )
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertNotEqual(0, exit_code, "injected blocked token must fail the gate")

    def test_report_names_only_hash_and_path(self) -> None:
        leaky_path = os.path.join(self.root, "src", "leaky.py")
        _write(leaky_path, "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN)
        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)
        self.assertTrue(report.leaked, "scan must record a leak")
        rendered = guard.format_report(report)
        self.assertIn("hash_prefix=%s" % self.digest[: guard.HASH_PREFIX_LEN], rendered)
        self.assertIn("leaky.py", rendered)
        self.assertNotIn(
            SYNTHETIC_BLOCKED_TOKEN,
            rendered,
            "report must never contain the plaintext blocked name",
        )

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = os.path.join(self.root, "bad_registry.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [SYNTHETIC_BLOCKED_TOKEN]}, handle)
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(bad_registry)

    def test_missing_registry_is_usage_error(self) -> None:
        exit_code = guard.main(
            [
                "--root",
                self.root,
                "--registry",
                os.path.join(self.root, "does-not-exist.json"),
                "--quiet",
            ]
        )
        self.assertEqual(2, exit_code, "missing registry must be a usage error")


if __name__ == "__main__":
    unittest.main()
