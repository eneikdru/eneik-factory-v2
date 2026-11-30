#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard.

Verification pyramid (BARCAN-TAG-06):
  * unit        - pure hashing, token extraction, registry validation
  * integration - registry + scan over a fixture tree, exit-code mapping
  * e2e         - the operator runner aborts before commit and reports the
                  offending file/line without printing the blocked value

Every assertion is deterministic: no clock, no randomness, no network.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


# A synthetic blocked name used only inside tests. It is not a real entity
# name; the guard never needs to know it, only its digest.
INJECTED_TOKEN = "ZzqInjectedSentinelName"
INJECTED_DIGEST = guard.sha256_hex(INJECTED_TOKEN)


def write(path: str, text: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(text)


def write_registry(path: str, digests) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class HashingUnitTest(unittest.TestCase):
    """Unit: pure hashing and normalisation."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))
        digest = guard.sha256_hex("abc")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())

    def test_sha256_hex_matches_known_vector(self):
        # SHA-256("abc") is a published, fixed vector.
        self.assertEqual(
            guard.sha256_hex("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_normalise_hash_strips_and_lowercases(self):
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_candidate_tokens_include_single_and_pair(self):
        tokens = list(guard.iter_candidate_tokens("alpha beta"))
        self.assertIn("alpha", tokens)
        self.assertIn("beta", tokens)
        self.assertIn("alpha beta", tokens)

    def test_candidate_tokens_ignore_short_fragments(self):
        tokens = list(guard.iter_candidate_tokens("a b c"))
        self.assertEqual(tokens, [])


class RegistryUnitTest(unittest.TestCase):
    """Unit: registry loading rejects anything that is not a digest."""

    def test_loads_valid_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            self.assertEqual(blocked, {INJECTED_DIGEST})

    def test_accepts_bare_list_form(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump([INJECTED_DIGEST], handle)
            self.assertEqual(
                guard.load_blocked_hashes(registry), {INJECTED_DIGEST}
            )

    def test_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_rejects_missing_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_rejects_malformed_json(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            write(registry, "{not json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)


class ScanIntegrationTest(unittest.TestCase):
    """Integration: registry + scan over a fixture tree."""

    def _scan_tree(self, files):
        with tempfile.TemporaryDirectory() as tmp:
            for rel, text in files.items():
                write(os.path.join(tmp, rel), text)
            blocked = {INJECTED_DIGEST}
            return guard.scan(tmp, blocked)

    def test_clean_tree_reports_no_leak(self):
        report = self._scan_tree({"src/clean.py": "print('hello')\n"})
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])
        self.assertGreater(report.files_scanned, 0)

    def test_injected_token_is_detected(self):
        report = self._scan_tree(
            {"src/leak.py": "value = '%s'\n" % INJECTED_TOKEN}
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        self.assertTrue(report.matches[0].path.endswith("leak.py"))
        self.assertEqual(report.matches[0].line, 1)

    def test_match_carries_no_plaintext(self):
        report = self._scan_tree(
            {"src/leak.py": "value = '%s'\n" % INJECTED_TOKEN}
        )
        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertNotIn(INJECTED_TOKEN, json.dumps(report.as_dict()))

    def test_malformed_line_does_not_crash(self):
        # Invalid UTF-8 bytes and control characters must not abort the scan.
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "src", "binaryish.py")
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as handle:
                handle.write(b"\xff\xfe garbage \x00 line\n")
            report = guard.scan(tmp, {INJECTED_DIGEST})
            self.assertFalse(report.leaked)
            self.assertGreaterEqual(report.files_scanned, 1)

    def test_skipped_directories_are_not_scanned(self):
        report = self._scan_tree(
            {
                "node_modules/pkg/leak.py": "x = '%s'\n" % INJECTED_TOKEN,
                "src/clean.py": "print('ok')\n",
            }
        )
        self.assertFalse(report.leaked)


class ExitCodeTest(unittest.TestCase):
    """Integration: exit-code mapping is the gate."""

    def _run(self, root, registry):
        return guard.main(
            ["--root", root, "--registry", registry, "--quiet"]
        )

    def test_exit_zero_when_clean(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(os.path.join(tmp, "src", "clean.py"), "print('ok')\n")
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_DIGEST])
            self.assertEqual(self._run(tmp, registry), 0)

    def test_exit_one_when_leaked(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(
                os.path.join(tmp, "src", "leak.py"),
                "x = '%s'\n" % INJECTED_TOKEN,
            )
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_DIGEST])
            self.assertEqual(self._run(tmp, registry), 1)

    def test_exit_two_when_registry_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(os.path.join(tmp, "src", "clean.py"), "print('ok')\n")
            self.assertEqual(
                self._run(tmp, os.path.join(tmp, "absent.json")), 2
            )


class OperatorJourneyE2ETest(unittest.TestCase):
    """E2E: the runner aborts before commit and names file/line only."""

    def test_runner_aborts_and_hides_blocked_value(self):
        runner = os.path.join(HERE, "run_leak_guard.sh")
        self.assertTrue(os.path.isfile(runner), "runner script missing")

        with tempfile.TemporaryDirectory() as tmp:
            write(
                os.path.join(tmp, "src", "leak.py"),
                "line one\nx = '%s'\n" % INJECTED_TOKEN,
            )
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_DIGEST])

            completed = subprocess.run(
                ["bash", runner, "--root", tmp, "--registry", registry],
                capture_output=True,
                text=True,
                timeout=120,
            )

            self.assertEqual(completed.returncode, 1)
            combined = completed.stdout + completed.stderr
            self.assertIn("leak.py", combined)
            self.assertIn(":2", combined)
            self.assertNotIn(INJECTED_TOKEN, combined)
            self.assertIn("ABORT", combined)

    def test_runner_passes_on_clean_tree(self):
        runner = os.path.join(HERE, "run_leak_guard.sh")
        with tempfile.TemporaryDirectory() as tmp:
            write(os.path.join(tmp, "src", "clean.py"), "print('ok')\n")
            registry = os.path.join(tmp, "blocked_hashes.json")
            write_registry(registry, [INJECTED_DIGEST])

            completed = subprocess.run(
                ["bash", runner, "--root", tmp, "--registry", registry],
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(completed.returncode, 0)
            self.assertIn("CLEAN", completed.stdout)


if __name__ == "__main__":
    unittest.main()
