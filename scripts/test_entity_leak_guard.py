#!/usr/bin/env python3
"""Unit and end-to-end tests for the blind SHA-256 entity leak guard.

Epistemic contract (BARCAN-TAG-06):
  * Every assertion here is falsifiable: each test names the input that would
    make it fail, and the injected-token test is a deliberate attempt to break
    the zero-leak guarantee rather than a confirmation that it holds.
  * The guard must never print a blocked value. The tests assert on the report
    text, so a regression that starts echoing plaintext fails loudly.
  * Exit codes are the gate: 0 clean, 1 leak, 2 usage/config error.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


# A token that is deliberately not a real entity name. It exists only so the
# tests can seed its digest into a throwaway registry and prove the guard
# detects it. The value never appears in the committed registry.
INJECTED_TOKEN = "Zz-Injected-Leak-Probe-0042"


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_guard(args, cwd=None):
    return subprocess.run(
        [sys.executable, GUARD] + list(args),
        cwd=cwd,
        capture_output=True,
        text=True,
    )


class HashingTests(unittest.TestCase):
    """Pure hashing and matching logic."""

    def test_sha256_hex_is_lowercase_and_stable(self):
        first = guard.sha256_hex("ENT-001")
        second = guard.sha256_hex("ENT-001")
        self.assertEqual(first, second)
        self.assertEqual(len(first), 64)
        self.assertEqual(first, first.lower())

    def test_sha256_hex_distinguishes_values(self):
        self.assertNotEqual(guard.sha256_hex("ENT-001"), guard.sha256_hex("ENT-002"))

    def test_normalise_hash_lowercases_and_trims(self):
        digest = guard.sha256_hex("ENT-001")
        self.assertEqual(guard.normalise_hash("  " + digest.upper() + "\n"), digest)

    def test_candidate_tokens_include_single_and_adjacent_pairs(self):
        candidates = list(guard.iter_candidate_tokens("alpha beta gamma"))
        self.assertIn("alpha", candidates)
        self.assertIn("beta", candidates)
        self.assertIn("alpha beta", candidates)
        self.assertIn("beta gamma", candidates)

    def test_candidate_tokens_ignore_single_characters(self):
        self.assertEqual(list(guard.iter_candidate_tokens("a b c")), [])

    def test_scan_line_records_match_without_plaintext(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("prefix " + INJECTED_TOKEN + " suffix", blocked, "f.txt", 7, report)
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "f.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])
        self.assertNotIn(INJECTED_TOKEN, json.dumps(report.as_dict()))

    def test_scan_line_clean_line_records_nothing(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("ENT-001 SLOT-00", blocked, "f.txt", 1, report)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_format_report_never_contains_the_blocked_value(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(INJECTED_TOKEN, blocked, "src/leak.txt", 3, report)
        rendered = guard.format_report(report)
        self.assertIn("src/leak.txt:3", rendered)
        self.assertIn("LEAK DETECTED", rendered)
        self.assertNotIn(INJECTED_TOKEN, rendered)


class RegistryLoadingTests(unittest.TestCase):
    """Malformed-line and malformed-registry handling."""

    def test_missing_registry_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_unreadable_json_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "broken.json")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("{not json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_short_hex_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["deadbeef"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_non_string_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [12345])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_bare_list_registry_is_accepted(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "list.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump([digest], handle)
            self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_uppercase_digest_is_normalised(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [digest.upper()])
            self.assertEqual(guard.load_blocked_hashes(path), {digest})


class ExitCodeTests(unittest.TestCase):
    """Exit-code mapping is the gate; it is asserted through the real process."""

    def test_clean_tree_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [])
            target = os.path.join(tmp, "clean.txt")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("ENT-001 SLOT-00\n")
            result = run_guard(["--root", tmp, "--registry", registry])
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("CLEAN", result.stdout)

    def test_injected_token_exits_one_and_aborts(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            target = os.path.join(tmp, "leak.txt")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("line one\n")
                handle.write("prefix " + INJECTED_TOKEN + " suffix\n")
            result = run_guard(["--root", tmp, "--registry", registry])
            self.assertEqual(result.returncode, 1, result.stderr)
            self.assertIn("leak.txt:2", result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_missing_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            result = run_guard(["--root", tmp, "--registry", os.path.join(tmp, "absent.json")])
            self.assertEqual(result.returncode, 2)

    def test_plaintext_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [INJECTED_TOKEN])
            result = run_guard(["--root", tmp, "--registry", registry])
            self.assertEqual(result.returncode, 2)

    def test_json_report_is_machine_readable_and_blind(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            target = os.path.join(tmp, "leak.txt")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write(INJECTED_TOKEN + "\n")
            result = run_guard(["--root", tmp, "--registry", registry, "--json"])
            self.assertEqual(result.returncode, 1)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(payload["matches"][0]["line"], 1)
            self.assertNotIn(INJECTED_TOKEN, result.stdout)

    def test_quiet_mode_reports_only_through_exit_code(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            target = os.path.join(tmp, "leak.txt")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write(INJECTED_TOKEN + "\n")
            result = run_guard(["--root", tmp, "--registry", registry, "--quiet"])
            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout.strip(), "")


class EndToEndOperatorJourneyTests(unittest.TestCase):
    """The operator journey: a leak aborts the run before commit."""

    def test_operator_sees_file_and_line_but_not_the_value(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            nested = os.path.join(tmp, "src", "main")
            os.makedirs(nested)
            offending = os.path.join(nested, "Leaky.java")
            with open(offending, "w", encoding="utf-8") as handle:
                handle.write("class Leaky {\n")
                handle.write("    // " + INJECTED_TOKEN + "\n")
                handle.write("}\n")

            result = run_guard(["--root", tmp, "--registry", registry])

            # The gate aborts: non-zero exit means the commit step never runs.
            self.assertEqual(result.returncode, 1)
            self.assertIn("Leaky.java:2", result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_clean_repository_allows_the_run(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            nested = os.path.join(tmp, "src")
            os.makedirs(nested)
            with open(os.path.join(nested, "Clean.java"), "w", encoding="utf-8") as handle:
                handle.write("class Clean {}\n")
            result = run_guard(["--root", tmp, "--registry", registry])
            self.assertEqual(result.returncode, 0)
            self.assertIn("CLEAN", result.stdout)

    def test_binary_and_skipped_directories_are_not_scanned(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [guard.sha256_hex(INJECTED_TOKEN)])
            skipped = os.path.join(tmp, ".eneik")
            os.makedirs(skipped)
            with open(os.path.join(skipped, "note.txt"), "w", encoding="utf-8") as handle:
                handle.write(INJECTED_TOKEN + "\n")
            result = run_guard(["--root", tmp, "--registry", registry])
            self.assertEqual(result.returncode, 0, result.stdout)


if __name__ == "__main__":
    unittest.main()
