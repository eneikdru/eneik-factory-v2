#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Design invariants (BARCAN-TAG-06):
  * Every test is deterministic: no randomness, no wall-clock, no network.
  * No plaintext blocked name is committed. Fixtures derive the blocked token
    at test time and register only its SHA-256 digest, mirroring the guard's
    own contract.
  * The suite proves the gate FAILS when it must (injected leak -> non-zero
    exit, hash-only report) as well as PASSES on a clean tree.

Run with:
    python3 -m unittest discover -s scripts/tests -p 'test_*.py' -v
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPTS_DIR = os.path.dirname(HERE)
REPO_ROOT = os.path.dirname(SCRIPTS_DIR)
GUARD_PATH = os.path.join(SCRIPTS_DIR, "entity_leak_guard.py")

# Import the guard as a module so unit tests exercise the real functions.
sys.path.insert(0, SCRIPTS_DIR)
import entity_leak_guard as guard  # noqa: E402


# A token that is deliberately NOT present anywhere in the repository. It is
# only ever written into a temporary fixture directory, never committed.
INJECTED_TOKEN = "zzq-injected-blocked-token-91fbd29e"


def write_registry(directory: str, digests) -> str:
    """Write a blocked-hash registry JSON file and return its path."""

    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_guard(root: str, registry: str, extra_args=None):
    """Invoke the guard as a subprocess and return (exit_code, stdout, stderr)."""

    argv = [
        sys.executable,
        GUARD_PATH,
        "--root",
        root,
        "--registry",
        registry,
    ]
    if extra_args:
        argv.extend(extra_args)
    completed = subprocess.run(
        argv,
        capture_output=True,
        text=True,
        check=False,
    )
    return completed.returncode, completed.stdout, completed.stderr


class HashComparisonUnitTests(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        digest = guard.sha256_hex("abc")
        self.assertEqual(
            digest,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )
        self.assertEqual(digest, digest.lower())

    def test_normalise_hash_lowercases_and_strips(self):
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_scan_line_records_match_for_blocked_token(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix %s suffix" % INJECTED_TOKEN,
            blocked,
            "fixture.txt",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])

    def test_scan_line_ignores_unblocked_token(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "clean.txt", 1, report)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_serialisation_contains_no_plaintext(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(INJECTED_TOKEN, blocked, "fixture.txt", 1, report)
        payload = json.dumps(report.as_dict())
        self.assertNotIn(INJECTED_TOKEN, payload)
        self.assertIn("hash_prefix", payload)


class RegistryValidationUnitTests(unittest.TestCase):
    """Unit tests over the guard's registry loading and code validation."""

    def test_loads_valid_digest_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            digest = guard.sha256_hex(INJECTED_TOKEN)
            registry = write_registry(tmp, [digest])
            loaded = guard.load_blocked_hashes(registry)
            self.assertEqual(loaded, {digest})

    def test_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_rejects_short_hex_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["deadbeef"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_rejects_non_hex_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_missing_registry_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            missing = os.path.join(tmp, "does-not-exist.json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(missing)


class InjectedLeakIntegrationTests(unittest.TestCase):
    """Integration tests driving the guard against seeded fixture trees."""

    def test_injected_blocked_token_fails_gate_with_hash_only_report(self):
        with tempfile.TemporaryDirectory() as tmp:
            fixture = os.path.join(tmp, "leaking.txt")
            with open(fixture, "w", encoding="utf-8") as handle:
                handle.write("harmless line\n")
                handle.write("leak: %s\n" % INJECTED_TOKEN)

            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            code, stdout, stderr = run_guard(tmp, registry)

            self.assertNotEqual(code, 0, "guard must fail on an injected leak")
            self.assertEqual(code, 1)
            self.assertIn("LEAK DETECTED", stdout)
            self.assertIn("leaking.txt", stdout)
            self.assertIn("hash_prefix=", stdout)
            # The report must never echo the plaintext blocked name.
            self.assertNotIn(INJECTED_TOKEN, stdout)
            self.assertNotIn(INJECTED_TOKEN, stderr)

    def test_injected_leak_json_report_names_only_hash_and_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            fixture = os.path.join(tmp, "leaking.py")
            with open(fixture, "w", encoding="utf-8") as handle:
                handle.write("TOKEN = '%s'\n" % INJECTED_TOKEN)

            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            code, stdout, _ = run_guard(tmp, registry, extra_args=["--json"])

            self.assertEqual(code, 1)
            payload = json.loads(stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(len(payload["matches"]), 1)
            match = payload["matches"][0]
            self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
            self.assertNotIn(INJECTED_TOKEN, stdout)

    def test_clean_tree_passes_gate(self):
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, "clean.txt"), "w", encoding="utf-8") as handle:
                handle.write("nothing blocked here\n")

            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            code, stdout, _ = run_guard(tmp, registry)

            self.assertEqual(code, 0)
            self.assertIn("result: CLEAN", stdout)
            self.assertIn("0 match", stdout.replace("match(es)", "match"))

    def test_malformed_registry_exits_with_config_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, "clean.txt"), "w", encoding="utf-8") as handle:
                handle.write("clean\n")
            registry = write_registry(tmp, [INJECTED_TOKEN])
            code, _, stderr = run_guard(tmp, registry)

            self.assertEqual(code, 2)
            self.assertIn("entity_leak_guard", stderr)
            self.assertNotIn(INJECTED_TOKEN, stderr)


class RepositoryCleanlinessTests(unittest.TestCase):
    """The committed repository must not contain any plaintext blocked name."""

    def test_repository_registry_holds_only_digests(self):
        registry_path = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        if not os.path.isfile(registry_path):
            self.skipTest("repository blocked-hash registry not present")
        loaded = guard.load_blocked_hashes(registry_path)
        for digest in loaded:
            self.assertEqual(len(digest), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_injected_token_is_absent_from_repository(self):
        # The fixture token must never be committed; if it were, the test
        # would be proving nothing about the guard.
        for dirpath, dirnames, filenames in os.walk(REPO_ROOT):
            dirnames[:] = [
                d for d in dirnames if d not in guard.SKIPPED_DIRS
            ]
            for filename in filenames:
                full = os.path.join(dirpath, filename)
                if not guard.is_scannable(full):
                    continue
                try:
                    with open(full, "r", encoding="utf-8", errors="replace") as handle:
                        if INJECTED_TOKEN in handle.read():
                            self.fail(
                                "fixture token leaked into repository file: %s"
                                % os.path.relpath(full, REPO_ROOT)
                            )
                except OSError:
                    continue


if __name__ == "__main__":
    unittest.main()
