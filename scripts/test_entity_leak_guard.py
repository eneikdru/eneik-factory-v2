#!/usr/bin/env python3
"""Unit and end-to-end tests for the blind SHA-256 entity leak guard.

Run with::

    python3 -m unittest scripts.test_entity_leak_guard -v

The tests are deterministic: every fixture is written to a temporary directory
and every hash is computed from a fixed literal, so no clock, random source or
network access feeds an assertion.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


SCRIPT_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")

# A fixed, obviously synthetic token. It is not a real entity name; it exists
# only so the tests can prove that a blocked digest is detected.
INJECTED_TOKEN = "ZzInjectedLeakTokenQq"
CLEAN_TOKEN = "ZzCleanTokenQq"


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def write_file(directory: str, name: str, content: str) -> str:
    path = os.path.join(directory, name)
    os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)
    return path


class HashingTest(unittest.TestCase):
    """Pure hashing and matching logic."""

    def test_sha256_hex_is_lowercase_64_char_digest(self):
        digest = guard.sha256_hex("abc")
        self.assertEqual(64, len(digest))
        self.assertEqual(digest.lower(), digest)
        self.assertEqual(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            digest,
        )

    def test_sha256_hex_is_deterministic(self):
        self.assertEqual(guard.sha256_hex(INJECTED_TOKEN), guard.sha256_hex(INJECTED_TOKEN))
        self.assertNotEqual(guard.sha256_hex(INJECTED_TOKEN), guard.sha256_hex(CLEAN_TOKEN))

    def test_normalise_hash_lowercases_and_trims(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        self.assertEqual(digest, guard.normalise_hash("  " + digest.upper() + "\n"))

    def test_candidate_tokens_include_single_tokens_and_adjacent_pairs(self):
        candidates = list(guard.iter_candidate_tokens("alpha beta gamma"))
        self.assertIn("alpha", candidates)
        self.assertIn("beta", candidates)
        self.assertIn("alpha beta", candidates)
        self.assertIn("beta gamma", candidates)

    def test_scan_line_records_a_match_for_a_blocked_digest(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))

        guard.scan_line(
            "prefix " + INJECTED_TOKEN + " suffix",
            blocked,
            "fixture.txt",
            7,
            report,
        )

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual("fixture.txt", match.path)
        self.assertEqual(7, match.line)
        self.assertEqual(guard.sha256_hex(INJECTED_TOKEN)[: guard.HASH_PREFIX_LEN], match.hash_prefix)

    def test_scan_line_records_no_match_for_a_clean_line(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))

        guard.scan_line("nothing to see here " + CLEAN_TOKEN, blocked, "fixture.txt", 1, report)

        self.assertFalse(report.leaked)
        self.assertEqual([], report.matches)
        self.assertGreater(report.hashes_compared, 0)

    def test_match_never_carries_plaintext(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(INJECTED_TOKEN, blocked, "fixture.txt", 1, report)

        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertNotIn(INJECTED_TOKEN, json.dumps(report.as_dict()))


class RegistryLoadingTest(unittest.TestCase):
    """Malformed-line and malformed-registry handling."""

    def test_missing_registry_raises_registry_error(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(directory, "absent.json"))

    def test_unreadable_registry_raises_registry_error(self):
        with tempfile.TemporaryDirectory() as directory:
            path = write_file(directory, "broken.json", "{not json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = write_registry(directory, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_non_hex_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = write_registry(directory, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_bare_list_registry_is_accepted(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "list.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump([guard.sha256_hex(INJECTED_TOKEN)], handle)
            loaded = guard.load_blocked_hashes(path)
            self.assertEqual({guard.sha256_hex(INJECTED_TOKEN)}, loaded)

    def test_malformed_lines_in_scanned_file_do_not_abort_the_scan(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "binaryish.txt")
            with open(path, "wb") as handle:
                handle.write(b"\xff\xfe broken \x00 bytes\n")
                handle.write(INJECTED_TOKEN.encode("utf-8") + b"\n")

            blocked = {guard.sha256_hex(INJECTED_TOKEN)}
            report = guard.scan(directory, blocked)

            self.assertTrue(report.leaked, "a leak after a malformed line must still be found")
            self.assertEqual(2, report.matches[0].line)


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: 0 clean, 1 leak, 2 configuration error."""

    def test_clean_scan_returns_zero(self):
        with tempfile.TemporaryDirectory() as directory:
            registry = write_registry(directory, [guard.sha256_hex(INJECTED_TOKEN)])
            write_file(directory, "clean.txt", "nothing blocked here\n")
            code = guard.main(["--root", directory, "--registry", registry, "--quiet"])
            self.assertEqual(0, code)

    def test_leak_returns_one(self):
        with tempfile.TemporaryDirectory() as directory:
            registry = write_registry(directory, [guard.sha256_hex(INJECTED_TOKEN)])
            write_file(directory, "leak.txt", INJECTED_TOKEN + "\n")
            code = guard.main(["--root", directory, "--registry", registry, "--quiet"])
            self.assertEqual(1, code)

    def test_missing_registry_returns_two(self):
        with tempfile.TemporaryDirectory() as directory:
            code = guard.main(
                [
                    "--root",
                    directory,
                    "--registry",
                    os.path.join(directory, "absent.json"),
                    "--quiet",
                ]
            )
            self.assertEqual(2, code)


class EndToEndOperatorJourneyTest(unittest.TestCase):
    """The real script, run as a subprocess, on a repository containing a leak."""

    def _run(self, root: str, registry: str):
        return subprocess.run(
            [
                sys.executable,
                SCRIPT_PATH,
                "--root",
                root,
                "--registry",
                registry,
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leak_aborts_the_run_and_names_file_and_line_without_the_value(self):
        with tempfile.TemporaryDirectory() as directory:
            registry = write_registry(directory, [guard.sha256_hex(INJECTED_TOKEN)])
            write_file(
                directory,
                "src/leaky_module.py",
                "first line\nsecond line\nvalue = '" + INJECTED_TOKEN + "'\n",
            )

            completed = self._run(directory, registry)

            self.assertEqual(1, completed.returncode, "a leak must abort the run")
            combined = completed.stdout + completed.stderr
            self.assertIn("leaky_module.py", combined, "the offending file must be named")
            self.assertIn(":3", combined, "the offending line must be named")
            self.assertNotIn(
                INJECTED_TOKEN,
                combined,
                "the blocked value must never be printed",
            )

    def test_clean_repository_is_allowed(self):
        with tempfile.TemporaryDirectory() as directory:
            registry = write_registry(directory, [guard.sha256_hex(INJECTED_TOKEN)])
            write_file(directory, "src/clean_module.py", "value = '" + CLEAN_TOKEN + "'\n")

            completed = self._run(directory, registry)

            self.assertEqual(0, completed.returncode, "a clean repository must be allowed")
            self.assertIn("CLEAN", completed.stdout)


if __name__ == "__main__":
    unittest.main()
