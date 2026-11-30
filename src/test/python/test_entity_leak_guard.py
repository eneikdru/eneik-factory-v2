#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Popper doctrine: a green run proves nothing unless the gate has been shown to
fail when it must. Every test here either injects a defect and asserts the
guard refuses, or asserts the guard's report never carries plaintext.

Hermeticity (AC4): the blocked token is synthesised at test time and only its
SHA-256 digest is written to the fixture registry, so no plaintext blocked
name exists anywhere in the repository.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class HashComparisonFalsificationTest(unittest.TestCase):
    """Unit level: the hash comparison must fire on an injected token."""

    def test_injected_blocked_token_is_detected(self):
        token = "Zq7InjectedBlockedToken"
        blocked = {_sha256(token)}
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % token)

            report = guard.scan(tmp, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual(target, match.path)
        self.assertEqual(_sha256(token)[: guard.HASH_PREFIX_LEN], match.hash_prefix)

    def test_report_never_contains_plaintext_token(self):
        token = "Zq7InjectedBlockedToken"
        blocked = {_sha256(token)}
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % token)
            report = guard.scan(tmp, blocked)

        rendered = guard.format_report(report)
        serialised = json.dumps(report.as_dict(), sort_keys=True)
        self.assertNotIn(token, rendered)
        self.assertNotIn(token, serialised)
        self.assertIn(target, rendered)
        self.assertIn(_sha256(token)[: guard.HASH_PREFIX_LEN], rendered)

    def test_clean_tree_reports_no_matches(self):
        blocked = {_sha256("Zq7InjectedBlockedToken")}
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing_to_see'\n")
            report = guard.scan(tmp, blocked)

        self.assertFalse(report.leaked)
        self.assertEqual(0, len(report.matches))
        self.assertGreater(report.hashes_compared, 0)

    def test_adjacent_token_pair_matches_separated_name(self):
        blocked = {_sha256("Zq7Injected BlockedToken")}
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, "leaking.md"), "w", encoding="utf-8") as handle:
                handle.write("prefix Zq7Injected BlockedToken suffix\n")
            report = guard.scan(tmp, blocked)

        self.assertTrue(report.leaked)


class RegistryValidationFalsificationTest(unittest.TestCase):
    """The registry loader must refuse anything that is not a digest."""

    def _write_registry(self, tmp: str, payload) -> str:
        path = os.path.join(tmp, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(payload, handle)
        return path

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": ["Zq7InjectedBlockedToken"]})
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_non_hex_digest_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": ["z" * 64]})
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_valid_digest_registry_loads(self):
        digest = _sha256("Zq7InjectedBlockedToken")
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": [digest.upper()]})
            loaded = guard.load_blocked_hashes(path)
        self.assertEqual({digest}, loaded)


class AuditPrIntegrationFalsificationTest(unittest.TestCase):
    """Integration level: the CLI gate must exit non-zero on a leaking tree."""

    def _run_guard(self, root: str, registry: str):
        return subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                root,
                "--registry",
                registry,
                "--json",
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leaking_tree_exits_non_zero_and_names_only_hash_and_path(self):
        token = "Zq7InjectedBlockedToken"
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": [_sha256(token)]}, handle)

            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            leaking = os.path.join(tree, "leaking.py")
            with open(leaking, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % token)

            result = self._run_guard(tree, registry)

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertNotIn(token, result.stdout)
        self.assertNotIn(token, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        self.assertEqual(leaking, payload["matches"][0]["path"])
        self.assertEqual(
            _sha256(token)[: guard.HASH_PREFIX_LEN],
            payload["matches"][0]["hash_prefix"],
        )

    def test_clean_tree_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": [_sha256("Zq7InjectedBlockedToken")]}, handle)

            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing_to_see'\n")

            result = self._run_guard(tree, registry)

        self.assertEqual(0, result.returncode, result.stderr)
        payload = json.loads(result.stdout)
        self.assertFalse(payload["leaked"])

    def test_malformed_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": ["Zq7InjectedBlockedToken"]}, handle)
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)

            result = self._run_guard(tree, registry)

        self.assertEqual(2, result.returncode)
        self.assertNotIn("Zq7InjectedBlockedToken", result.stderr)


if __name__ == "__main__":
    unittest.main()
