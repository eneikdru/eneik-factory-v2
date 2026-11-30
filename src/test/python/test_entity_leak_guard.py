#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Design notes:
  * The blocked plaintext name is generated inside the test at runtime and
    hashed with the same sha256_hex helper the guard uses. It is never
    committed to the repository, so no test depends on a plaintext blocked
    name existing inside the repo.
  * Every assertion about the gate's verdict is made against a real
    subprocess exit code, not a mocked return value (Tarski T-schema: the
    PASS status is true iff the guard actually returned 0).
  * The report is asserted to contain only the hash prefix and file path,
    never the plaintext token.
"""

from __future__ import annotations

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


class HashComparisonUnitTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        first = guard.sha256_hex("fixture-token")
        second = guard.sha256_hex("fixture-token")
        self.assertEqual(first, second)
        self.assertEqual(first, first.lower())
        self.assertEqual(len(first), 64)

    def test_normalise_hash_lowercases_and_strips(self):
        digest = guard.sha256_hex("fixture-token")
        self.assertEqual(guard.normalise_hash("  " + digest.upper() + "\n"), digest)

    def test_scan_line_records_match_for_blocked_token(self):
        token = "injected-blocked-token-7f3a"
        blocked = {guard.sha256_hex(token)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix " + token + " suffix",
            blocked,
            "fixture.py",
            3,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.py")
        self.assertEqual(match.line, 3)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN])

    def test_scan_line_clean_when_token_not_blocked(self):
        blocked = {guard.sha256_hex("some-other-token")}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("harmless content here", blocked, "fixture.py", 1, report)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_dict_carries_no_plaintext(self):
        token = "injected-blocked-token-7f3a"
        blocked = {guard.sha256_hex(token)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(token, blocked, "fixture.py", 1, report)
        payload = json.dumps(report.as_dict())
        self.assertNotIn(token, payload)
        self.assertIn("hash_prefix", payload)


class RegistryValidationUnitTest(unittest.TestCase):
    """Unit tests over the registry loader's code validation."""

    def _write_registry(self, payload) -> str:
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump(payload, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_accepts_valid_digest_list(self):
        digest = guard.sha256_hex("fixture-token")
        path = self._write_registry({"blocked_hashes": [digest]})
        self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_rejects_plaintext_entry(self):
        path = self._write_registry({"blocked_hashes": ["not-a-hash"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_non_hex_digest(self):
        path = self._write_registry({"blocked_hashes": ["z" * 64]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self):
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(REPO_ROOT, "does-not-exist.json"))


class GuardSubprocessIntegrationTest(unittest.TestCase):
    """End-to-end tests driving the guard as a real subprocess."""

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

    def _seed_tree(self, directory: str, token: str) -> None:
        with open(os.path.join(directory, "leaking.py"), "w", encoding="utf-8") as handle:
            handle.write("# harmless header\n")
            handle.write("value = \"" + token + "\"\n")

    def _write_registry(self, directory: str, token: str) -> str:
        path = os.path.join(directory, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [guard.sha256_hex(token)]}, handle)
        return path

    def test_leaking_tree_is_refused_with_non_zero_exit(self):
        token = "injected-blocked-token-7f3a"
        with tempfile.TemporaryDirectory() as workdir:
            scan_root = os.path.join(workdir, "tree")
            os.makedirs(scan_root)
            self._seed_tree(scan_root, token)
            registry = self._write_registry(workdir, token)

            result = self._run_guard(scan_root, registry)

            self.assertNotEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.returncode, 1, result.stderr)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(len(payload["matches"]), 1)
            match = payload["matches"][0]
            self.assertTrue(match["path"].endswith("leaking.py"))
            self.assertEqual(
                match["hash_prefix"], guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN]
            )
            self.assertNotIn(token, result.stdout)
            self.assertNotIn(token, result.stderr)

    def test_clean_tree_passes_with_zero_exit(self):
        token = "injected-blocked-token-7f3a"
        with tempfile.TemporaryDirectory() as workdir:
            scan_root = os.path.join(workdir, "tree")
            os.makedirs(scan_root)
            with open(os.path.join(scan_root, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 1\n")
            registry = self._write_registry(workdir, token)

            result = self._run_guard(scan_root, registry)

            self.assertEqual(result.returncode, 0, result.stderr)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["matches"], [])
            self.assertGreaterEqual(payload["files_scanned"], 1)

    def test_malformed_registry_returns_usage_error(self):
        with tempfile.TemporaryDirectory() as workdir:
            scan_root = os.path.join(workdir, "tree")
            os.makedirs(scan_root)
            registry = os.path.join(workdir, "bad.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": ["plaintext-name"]}, handle)

            result = self._run_guard(scan_root, registry)

            self.assertEqual(result.returncode, 2, result.stderr)


if __name__ == "__main__":
    unittest.main()
