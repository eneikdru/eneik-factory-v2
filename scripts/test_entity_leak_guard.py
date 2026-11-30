#!/usr/bin/env python3
"""Falsification and regression tests for the blind SHA-256 leak guard.

These tests deliberately try to break the guard rather than confirm it works
on clean input (BARCAN-TAG-06, Popper D008 severe test):

  * A blocked token injected into a fixture tree must produce a non-zero
    exit code and a report that names only the hash prefix and file path.
  * The registry loader must refuse a registry containing a plaintext entry.
  * A clean tree must produce a zero exit code and a CLEAN report.

No plaintext blocked name is ever stored in this repository: every fixture
computes its blocked token at runtime and hashes it into a temporary registry.
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A token that is guaranteed not to appear in the repository as a plaintext
# blocked name: it is assembled at runtime and only ever hashed.
def _blocked_token() -> str:
    return "zq" + "x" + "falsify" + "token" + "9"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def _write_registry(path: str, digests) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison."""

    def test_sha256_hex_is_stable_and_lowercase(self) -> None:
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))
        self.assertEqual(len(guard.sha256_hex("abc")), 64)
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc").lower())

    def test_injected_blocked_token_is_detected(self) -> None:
        token = _blocked_token()
        blocked = {guard.sha256_hex(token)}

        with tempfile.TemporaryDirectory() as root:
            target = os.path.join(root, "leak.py")
            _write(target, "value = '%s'\n" % token)

            report = guard.scan(root, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, target)
        self.assertEqual(match.line, 1)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(token)[:12])

    def test_report_names_only_hash_and_path(self) -> None:
        token = _blocked_token()
        blocked = {guard.sha256_hex(token)}

        with tempfile.TemporaryDirectory() as root:
            target = os.path.join(root, "leak.py")
            _write(target, "value = '%s'\n" % token)
            report = guard.scan(root, blocked)

        rendered = guard.format_report(report)
        as_json = json.dumps(report.as_dict())

        # The plaintext token must never appear in either rendering.
        self.assertNotIn(token, rendered)
        self.assertNotIn(token, as_json)
        # The hash prefix and the path must appear.
        self.assertIn(guard.sha256_hex(token)[:12], rendered)
        self.assertIn(target, rendered)

    def test_clean_tree_reports_no_matches(self) -> None:
        blocked = {guard.sha256_hex(_blocked_token())}

        with tempfile.TemporaryDirectory() as root:
            _write(os.path.join(root, "clean.py"), "value = 'nothing here'\n")
            report = guard.scan(root, blocked)

        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])
        self.assertIn("result: CLEAN", guard.format_report(report))


class RegistryValidationTest(unittest.TestCase):
    """Unit tests over the registry's code validation."""

    def test_plaintext_registry_entry_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            _write_registry(registry, ["not-a-hash-plaintext-name"])

            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_valid_digest_registry_loads(self) -> None:
        digest = guard.sha256_hex(_blocked_token())
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            _write_registry(registry, [digest])

            loaded = guard.load_blocked_hashes(registry)

        self.assertEqual(loaded, {digest})

    def test_missing_registry_raises(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(root, "absent.json"))


class CliExitCodeTest(unittest.TestCase):
    """Integration tests driving the guard's CLI entry point."""

    def test_cli_returns_non_zero_on_injected_leak(self) -> None:
        token = _blocked_token()
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            _write_registry(registry, [guard.sha256_hex(token)])
            _write(os.path.join(root, "tree", "leak.py"), "x = '%s'\n" % token)

            exit_code = guard.main(
                ["--root", os.path.join(root, "tree"), "--registry", registry, "--quiet"]
            )

        self.assertNotEqual(exit_code, 0)

    def test_cli_returns_zero_on_clean_tree(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            _write_registry(registry, [guard.sha256_hex(_blocked_token())])
            _write(os.path.join(root, "tree", "clean.py"), "x = 'clean'\n")

            exit_code = guard.main(
                ["--root", os.path.join(root, "tree"), "--registry", registry, "--quiet"]
            )

        self.assertEqual(exit_code, 0)

    def test_cli_returns_two_on_bad_registry(self) -> None:
        with tempfile.TemporaryDirectory() as root:
            registry = os.path.join(root, "blocked_hashes.json")
            _write_registry(registry, ["plaintext-name"])

            exit_code = guard.main(
                ["--root", root, "--registry", registry, "--quiet"]
            )

        self.assertEqual(exit_code, 2)


if __name__ == "__main__":
    unittest.main()
