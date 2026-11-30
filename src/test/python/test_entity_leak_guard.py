#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Design notes (BARCAN-TAG-06, Popper D008):
  * Every test that asserts a PASS is backed by a real execution of the guard
    (in-process ``main()`` or a real subprocess), never by a mock.
  * No plaintext blocked name is committed to the repository. Fixtures build
    the blocked token at runtime, hash it, and write only the digest into a
    temporary registry file.
  * All inputs are deterministic: fixed strings, fixed temporary directories,
    no randomness and no wall-clock dependence.

Run with:
    python3 -m unittest discover -s src/test/python -p 'test_*.py' -v
"""

from __future__ import annotations

import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
GUARD_PATH = os.path.join(SCRIPTS_DIR, "entity_leak_guard.py")

if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A token that is *not* a real blocked name. It is generated here, hashed, and
# only the digest is ever written to disk. The plaintext never leaves this
# module's memory and is never committed.
INJECTED_TOKEN = "injected-fixture-token-" + "a1b2c3d4"
INJECTED_DIGEST = guard.sha256_hex(INJECTED_TOKEN)


def write_registry(directory: str, digests) -> str:
    """Write a temporary blocked-hash registry and return its path."""

    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def write_file(directory: str, name: str, content: str) -> str:
    """Write a fixture file under ``directory`` and return its path."""

    path = os.path.join(directory, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)
    return path


class HashComparisonUnitTests(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))
        self.assertEqual(len(guard.sha256_hex("abc")), 64)
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc").lower())

    def test_normalise_hash_lowercases_and_strips(self):
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_scan_line_records_match_for_blocked_token(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "prefix %s suffix" % INJECTED_TOKEN,
            {INJECTED_DIGEST},
            "fixture.txt",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, INJECTED_DIGEST[: guard.HASH_PREFIX_LEN])

    def test_scan_line_clean_when_token_not_blocked(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "nothing interesting here",
            {INJECTED_DIGEST},
            "fixture.txt",
            1,
            report,
        )
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_dict_carries_no_plaintext(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            INJECTED_TOKEN,
            {INJECTED_DIGEST},
            "fixture.txt",
            1,
            report,
        )
        payload = report.matches[0].as_dict()
        self.assertEqual(set(payload.keys()), {"path", "line", "hash_prefix"})
        serialised = json.dumps(payload)
        self.assertNotIn(INJECTED_TOKEN, serialised)

    def test_format_report_never_prints_plaintext(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            INJECTED_TOKEN,
            {INJECTED_DIGEST},
            "fixture.txt",
            1,
            report,
        )
        rendered = guard.format_report(report)
        self.assertIn("LEAK DETECTED", rendered)
        self.assertNotIn(INJECTED_TOKEN, rendered)


class RegistryValidationUnitTests(unittest.TestCase):
    """Unit tests over the registry loader's code validation."""

    def test_loads_valid_digest_list(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [INJECTED_DIGEST])
            loaded = guard.load_blocked_hashes(path)
        self.assertEqual(loaded, {INJECTED_DIGEST})

    def test_loads_bare_list_form(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump([INJECTED_DIGEST], handle)
            loaded = guard.load_blocked_hashes(path)
        self.assertEqual(loaded, {INJECTED_DIGEST})

    def test_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["not-a-hash"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_non_hex_digest(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_rejects_non_string_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [12345])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)


class SeededLeakIntegrationTests(unittest.TestCase):
    """Integration tests: drive the guard CLI against a seeded leaking tree."""

    def test_cli_refuses_seeded_leaking_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            write_file(tree, "src/leak.py", "value = '%s'\n" % INJECTED_TOKEN)
            write_file(tree, "src/clean.py", "value = 'harmless'\n")
            registry = write_registry(tmp, [INJECTED_DIGEST])

            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD_PATH,
                    "--root",
                    tree,
                    "--registry",
                    registry,
                    "--json",
                ],
                capture_output=True,
                text=True,
                check=False,
            )

        self.assertNotEqual(completed.returncode, 0)
        self.assertEqual(completed.returncode, 1)
        payload = json.loads(completed.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertTrue(match["path"].endswith("leak.py"))
        self.assertEqual(match["hash_prefix"], INJECTED_DIGEST[: guard.HASH_PREFIX_LEN])
        self.assertNotIn(INJECTED_TOKEN, completed.stdout)
        self.assertNotIn(INJECTED_TOKEN, completed.stderr)

    def test_cli_passes_clean_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            write_file(tree, "src/clean.py", "value = 'harmless'\n")
            registry = write_registry(tmp, [INJECTED_DIGEST])

            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD_PATH,
                    "--root",
                    tree,
                    "--registry",
                    registry,
                    "--json",
                ],
                capture_output=True,
                text=True,
                check=False,
            )

        self.assertEqual(completed.returncode, 0)
        payload = json.loads(completed.stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertGreaterEqual(payload["files_scanned"], 1)

    def test_cli_usage_error_returns_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD_PATH,
                    "--root",
                    tree,
                    "--registry",
                    os.path.join(tmp, "absent.json"),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
        self.assertEqual(completed.returncode, 2)

    def test_main_in_process_returns_non_zero_on_leak(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            write_file(tree, "notes.md", "%s\n" % INJECTED_TOKEN)
            registry = write_registry(tmp, [INJECTED_DIGEST])

            stdout = io.StringIO()
            stderr = io.StringIO()
            with redirect_stdout(stdout), redirect_stderr(stderr):
                code = guard.main(
                    ["--root", tree, "--registry", registry, "--quiet"]
                )

        self.assertEqual(code, 1)
        self.assertEqual(stdout.getvalue(), "")
        self.assertNotIn(INJECTED_TOKEN, stderr.getvalue())


class CleanRepositoryEndToEndTests(unittest.TestCase):
    """End-to-end: run the guard on the real repository with the real registry."""

    def test_repository_is_clean_against_committed_registry(self):
        registry = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        self.assertTrue(os.path.isfile(registry), "committed registry missing")

        completed = subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                REPO_ROOT,
                "--registry",
                registry,
                "--json",
            ],
            capture_output=True,
            text=True,
            check=False,
        )

        self.assertEqual(completed.returncode, 0, completed.stderr)
        payload = json.loads(completed.stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertGreater(payload["files_scanned"], 0)

    def test_committed_registry_contains_only_digests(self):
        registry = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        loaded = guard.load_blocked_hashes(registry)
        for digest in loaded:
            self.assertEqual(len(digest), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in digest))


if __name__ == "__main__":
    unittest.main()
