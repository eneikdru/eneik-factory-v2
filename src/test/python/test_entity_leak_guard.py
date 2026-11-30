#!/usr/bin/env python3
"""Falsification suite for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Popper D008: a guard is only proven when it is shown to FAIL on a leaking
input. Every test here injects a defect and asserts the gate refuses.

Hermeticity (AC4): no plaintext blocked name is committed. Blocked tokens are
synthesised inside the test, hashed with the same sha256_hex helper, and
written into a temporary registry. The repository itself never contains a
plaintext blocked name.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
)
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402

GUARD_SCRIPT = os.path.join(SCRIPTS_DIR, "entity_leak_guard.py")


def _synthetic_blocked_token(suffix: str) -> str:
    """Build a blocked token at runtime so no plaintext name is committed."""

    return "blocked" + "_" + "token" + "_" + suffix


def _write_registry(directory: str, tokens) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    payload = {"blocked_hashes": [guard.sha256_hex(t) for t in tokens]}
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle)
    return path


class HashComparisonFalsificationTest(unittest.TestCase):
    """AC1: injected blocked token yields non-zero and a hash-only report."""

    def test_injected_blocked_token_is_detected(self):
        token = _synthetic_blocked_token("alpha")
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [token])
            blocked = guard.load_blocked_hashes(registry_path)
            self.assertEqual(1, len(blocked))

            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % token)

            report = guard.scan(tmp, blocked, files=[target])
            self.assertTrue(report.leaked)
            self.assertEqual(1, len(report.matches))
            match = report.matches[0]
            self.assertEqual(target, match.path)
            self.assertEqual(guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN], match.hash_prefix)

    def test_report_never_contains_plaintext_token(self):
        token = _synthetic_blocked_token("beta")
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [token])
            blocked = guard.load_blocked_hashes(registry_path)
            target = os.path.join(tmp, "leaking.md")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("prefix %s suffix\n" % token)

            report = guard.scan(tmp, blocked, files=[target])
            rendered = guard.format_report(report)
            self.assertNotIn(token, rendered)
            self.assertIn("hash_prefix=", rendered)
            self.assertIn(target, rendered)

    def test_clean_tree_reports_no_matches(self):
        token = _synthetic_blocked_token("gamma")
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [token])
            blocked = guard.load_blocked_hashes(registry_path)
            target = os.path.join(tmp, "clean.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("print('nothing to see')\n")

            report = guard.scan(tmp, blocked, files=[target])
            self.assertFalse(report.leaked)
            self.assertEqual(0, len(report.matches))

    def test_adjacent_token_pair_matches_separated_name(self):
        first = _synthetic_blocked_token("delta")
        second = "tail"
        combined = first + " " + second
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [combined])
            blocked = guard.load_blocked_hashes(registry_path)
            target = os.path.join(tmp, "pair.txt")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("%s %s\n" % (first, second))

            report = guard.scan(tmp, blocked, files=[target])
            self.assertTrue(report.leaked)


class RegistryValidationFalsificationTest(unittest.TestCase):
    """AC1: malformed catalogue is rejected, never silently accepted."""

    def test_plaintext_entry_in_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": ["not-a-hash"]}, handle)
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_non_list_blocked_hashes_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": "deadbeef"}, handle)
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)


class CliExitCodeFalsificationTest(unittest.TestCase):
    """AC2: driving the script against a seeded leaking tree exits non-zero."""

    def _run(self, root: str, registry: str):
        return subprocess.run(
            [sys.executable, GUARD_SCRIPT, "--root", root, "--registry", registry, "--json"],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_seeded_leaking_tree_exits_non_zero(self):
        token = _synthetic_blocked_token("epsilon")
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [token])
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "leak.java"), "w", encoding="utf-8") as handle:
                handle.write("String s = \"%s\";\n" % token)

            result = self._run(tree, registry_path)
            self.assertNotEqual(0, result.returncode)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(1, len(payload["matches"]))
            self.assertNotIn(token, result.stdout)

    def test_clean_tree_exits_zero(self):
        token = _synthetic_blocked_token("zeta")
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = _write_registry(tmp, [token])
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "clean.java"), "w", encoding="utf-8") as handle:
                handle.write("class Clean {}\n")

            result = self._run(tree, registry_path)
            self.assertEqual(0, result.returncode)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])

    def test_malformed_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked_hashes.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": ["plaintext-name"]}, handle)
            result = self._run(tmp, path)
            self.assertEqual(2, result.returncode)


if __name__ == "__main__":
    unittest.main()
