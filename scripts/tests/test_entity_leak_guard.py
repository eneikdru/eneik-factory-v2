#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately inject a blocked token into a seeded tree and assert
that the guard refuses (non-zero exit) and that its report names only the hash
prefix and file path. The blocked token is generated at runtime and only its
digest is written to the fixture registry, so no plaintext blocked name exists
anywhere in the repository (Acceptance Criterion 4).

Run with:
    python3 -m pytest scripts/tests/test_entity_leak_guard.py -q
or, without pytest:
    python3 -m unittest discover -s scripts/tests -p 'test_*.py'
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# Import the guard module directly for unit-level assertions.
sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))
import entity_leak_guard as guard  # noqa: E402


# A token that is NOT a real blocked name. It is generated here so the test
# never depends on a plaintext blocked name existing in the repository.
INJECTED_TOKEN = "zz-injected-blocked-token-9f3a"


def _write_registry(path: str, digests) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def _run_guard(root: str, registry: str):
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--registry", registry],
        capture_output=True,
        text=True,
    )


class HashComparisonUnitTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertEqual(digest, guard.sha256_hex(INJECTED_TOKEN))

    def test_scan_line_records_match_without_plaintext(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix %s suffix" % INJECTED_TOKEN,
            blocked,
            "seeded/file.py",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "seeded/file.py")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])
        # The report must never carry the plaintext token.
        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_clean_line_produces_no_match(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "clean/file.py", 1, report)
        self.assertFalse(report.leaked)

    def test_registry_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)


class SeededLeakingTreeIntegrationTest(unittest.TestCase):
    """Integration test: drive the guard against a seeded leaking tree."""

    def test_injected_token_is_caught_and_gate_refuses(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [guard.sha256_hex(INJECTED_TOKEN)])

            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            leaking = os.path.join(tree, "leaking.py")
            with open(leaking, "w", encoding="utf-8") as handle:
                handle.write("# seeded leak\nvalue = '%s'\n" % INJECTED_TOKEN)

            result = _run_guard(tree, registry)
            self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("LEAK", result.stdout)
            self.assertIn("leaking.py", result.stdout)
            self.assertIn("hash_prefix=", result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stdout)
            self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [guard.sha256_hex(INJECTED_TOKEN)])

            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing blocked here'\n")

            result = _run_guard(tree, registry)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("result: CLEAN", result.stdout)

    def test_missing_registry_is_config_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            result = _run_guard(tmp, os.path.join(tmp, "absent.json"))
            self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
