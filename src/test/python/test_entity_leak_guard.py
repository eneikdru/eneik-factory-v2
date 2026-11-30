#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Epistemic stance (BARCAN-TAG-06, Popper D008): the guard is only proven when a
seeded leak makes it fail. Every test here either injects a defect and asserts
the guard refuses, or asserts a property that a broken guard would violate.

No plaintext blocked name is committed: the fixture token is generated inside
the test and only its SHA-256 digest is written to the temporary registry.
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
from typing import List, Tuple

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module without packaging it."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# A token that exists only inside this test process. It is never written to the
# repository in plaintext; only its digest reaches the temporary registry.
FIXTURE_TOKEN = "zq-fixture-blocked-token-7f3a"
FIXTURE_DIGEST = hashlib.sha256(FIXTURE_TOKEN.encode("utf-8")).hexdigest()


def _write_registry(directory: str, digests: List[str]) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)
    return path


def _write_file(directory: str, relative: str, content: str) -> str:
    full = os.path.join(directory, relative)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w", encoding="utf-8") as handle:
        handle.write(content)
    return full


def _run_guard(args: List[str]) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD_PATH] + args,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
    )


class HashComparisonTest(unittest.TestCase):
    """Unit level: the hash comparison itself must be exact and case-stable."""

    def test_sha256_hex_matches_reference_digest(self) -> None:
        self.assertEqual(
            guard.sha256_hex(FIXTURE_TOKEN),
            hashlib.sha256(FIXTURE_TOKEN.encode("utf-8")).hexdigest(),
        )

    def test_normalise_hash_lowercases_and_trims(self) -> None:
        self.assertEqual(
            guard.normalise_hash("  " + FIXTURE_DIGEST.upper() + "  "),
            FIXTURE_DIGEST,
        )

    def test_scan_line_records_match_for_blocked_token(self) -> None:
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "prefix %s suffix" % FIXTURE_TOKEN,
            {FIXTURE_DIGEST},
            "fixture.txt",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, FIXTURE_DIGEST[: guard.HASH_PREFIX_LEN])

    def test_scan_line_is_clean_for_unrelated_token(self) -> None:
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "nothing interesting here",
            {FIXTURE_DIGEST},
            "fixture.txt",
            1,
            report,
        )
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_serialisation_carries_no_plaintext(self) -> None:
        match = guard.Match(
            path="a/b.txt", line=3, hash_prefix=FIXTURE_DIGEST[:12]
        )
        payload = json.dumps(match.as_dict())
        self.assertNotIn(FIXTURE_TOKEN, payload)
        self.assertEqual(
            set(match.as_dict().keys()), {"path", "line", "hash_prefix"}
        )


class RegistryValidationTest(unittest.TestCase):
    """The registry loader must refuse anything that is not a hex digest."""

    def test_plaintext_entry_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, [FIXTURE_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_short_digest_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, [FIXTURE_DIGEST[:32]])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_non_hex_digest_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_missing_registry_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_valid_digest_is_accepted(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = _write_registry(tmp, [FIXTURE_DIGEST.upper()])
            self.assertEqual(guard.load_blocked_hashes(path), {FIXTURE_DIGEST})


class SeededLeakIntegrationTest(unittest.TestCase):
    """Integration: the CLI must refuse a tree that actually leaks."""

    def test_cli_exits_non_zero_and_names_only_hash_and_path(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, [FIXTURE_DIGEST])
            tree = os.path.join(tmp, "tree")
            _write_file(
                tree,
                "src/leaking_module.py",
                "# seeded leak below\nVALUE = '%s'\n" % FIXTURE_TOKEN,
            )

            result = _run_guard(
                ["--root", tree, "--registry", registry, "--json"]
            )

            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(result.returncode, 1)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(payload["registry_size"], 1)
            self.assertGreaterEqual(len(payload["matches"]), 1)
            for match in payload["matches"]:
                self.assertEqual(
                    set(match.keys()), {"path", "line", "hash_prefix"}
                )
                self.assertTrue(match["path"].endswith("leaking_module.py"))
                self.assertEqual(
                    match["hash_prefix"], FIXTURE_DIGEST[: guard.HASH_PREFIX_LEN]
                )
            self.assertNotIn(FIXTURE_TOKEN, result.stdout)
            self.assertNotIn(FIXTURE_TOKEN, result.stderr)

    def test_cli_exit_code_is_two_on_malformed_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, [FIXTURE_TOKEN])
            tree = os.path.join(tmp, "tree")
            _write_file(tree, "clean.txt", "nothing to see\n")

            result = _run_guard(["--root", tree, "--registry", registry])

            self.assertEqual(result.returncode, 2)
            self.assertNotIn(FIXTURE_TOKEN, result.stdout)
            self.assertNotIn(FIXTURE_TOKEN, result.stderr)

    def test_quiet_mode_still_fails_on_leak(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, [FIXTURE_DIGEST])
            tree = os.path.join(tmp, "tree")
            _write_file(tree, "notes.md", "token: %s\n" % FIXTURE_TOKEN)

            result = _run_guard(
                ["--root", tree, "--registry", registry, "--quiet"]
            )

            self.assertEqual(result.returncode, 1)
            self.assertEqual(result.stdout.strip(), "")


class CleanTreeEndToEndTest(unittest.TestCase):
    """End to end: a clean tree passes and reports zero matches."""

    def test_clean_tree_passes_with_zero_matches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, [FIXTURE_DIGEST])
            tree = os.path.join(tmp, "tree")
            _write_file(tree, "src/clean_module.py", "VALUE = 'harmless'\n")
            _write_file(tree, "docs/clean.md", "# Clean\n\nNo leaks.\n")

            result = _run_guard(
                ["--root", tree, "--registry", registry, "--json"]
            )

            self.assertEqual(result.returncode, 0)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["matches"], [])
            self.assertEqual(payload["files_scanned"], 2)

    def test_skipped_directories_are_not_scanned(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = _write_registry(tmp, [FIXTURE_DIGEST])
            tree = os.path.join(tmp, "tree")
            _write_file(
                tree,
                "node_modules/leak.py",
                "VALUE = '%s'\n" % FIXTURE_TOKEN,
            )
            _write_file(tree, "src/clean.py", "VALUE = 'harmless'\n")

            result = _run_guard(
                ["--root", tree, "--registry", registry, "--json"]
            )

            self.assertEqual(result.returncode, 0)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["files_scanned"], 1)


class RepositoryRegistryTest(unittest.TestCase):
    """The committed registry must stay digest-only and loadable."""

    def test_committed_registry_loads_and_holds_only_digests(self) -> None:
        registry_path = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        digests = guard.load_blocked_hashes(registry_path)
        for digest in digests:
            self.assertEqual(len(digest), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in digest))


if __name__ == "__main__":
    unittest.main()
