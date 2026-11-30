#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Epistemic stance (BARCAN-TAG-06, Popper D008): a green run on a clean tree
proves nothing. Every test here tries to make the guard fail in a way it is
supposed to fail, and asserts that it does.

Invariants asserted:
  * A blocked token injected into a fixture produces a non-zero exit code.
  * The report names only the hash prefix and the file path - never the
    plaintext token.
  * A malformed registry (plaintext entry, bad digest, missing file) is
    rejected with exit code 2 rather than silently treated as empty.
  * A clean tree passes with exit code 0 and zero matches.

No plaintext blocked name is committed: the blocked token is generated at
test time and only its SHA-256 digest is written into the fixture registry.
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
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module for unit-level tests."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# A token that is not a real blocked name and is not committed anywhere as a
# blocked entry. It exists only inside this test process; only its digest is
# ever written to disk.
INJECTED_TOKEN = "zq-injected-leak-token-7f3a9c"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def write_registry(directory: str, digests: List[str]) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)
    return path


def write_file(directory: str, relative_path: str, content: str) -> str:
    full_path = os.path.join(directory, relative_path)
    os.makedirs(os.path.dirname(full_path), exist_ok=True)
    with open(full_path, "w", encoding="utf-8") as handle:
        handle.write(content)
    return full_path


def run_guard(args: List[str]) -> Tuple[int, str, str]:
    """Run the guard as a real subprocess and return (code, stdout, stderr)."""

    completed = subprocess.run(
        [sys.executable, GUARD_PATH] + args,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
    )
    return completed.returncode, completed.stdout, completed.stderr


class HashComparisonUnitTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_matches_reference_digest(self) -> None:
        self.assertEqual(
            guard.sha256_hex("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_normalise_hash_lowercases_and_strips(self) -> None:
        digest = sha256_hex(INJECTED_TOKEN)
        self.assertEqual(guard.normalise_hash("  " + digest.upper() + "\n"), digest)

    def test_scan_line_records_match_for_blocked_token(self) -> None:
        blocked = {sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix %s suffix" % INJECTED_TOKEN,
            blocked,
            "fixture.py",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.py")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, sha256_hex(INJECTED_TOKEN)[:12])

    def test_scan_line_clean_line_records_no_match(self) -> None:
        blocked = {sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "fixture.py", 1, report)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_report_never_contains_plaintext_token(self) -> None:
        blocked = {sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(INJECTED_TOKEN, blocked, "fixture.py", 3, report)
        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertIn("fixture.py", rendered)
        self.assertIn(sha256_hex(INJECTED_TOKEN)[:12], rendered)


class RegistryValidationUnitTest(unittest.TestCase):
    """The registry loader must refuse anything that is not a hex digest."""

    def test_loads_valid_digest_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            digest = sha256_hex(INJECTED_TOKEN)
            path = write_registry(tmp, [digest])
            self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_rejects_plaintext_entry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [INJECTED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_short_digest(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["deadbeef"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))


class GuardCliFalsificationTest(unittest.TestCase):
    """Integration: drive the real CLI against seeded trees."""

    def test_injected_leak_refuses_with_non_zero_exit(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [sha256_hex(INJECTED_TOKEN)])
            tree = os.path.join(tmp, "tree")
            write_file(tree, "src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)

            code, stdout, stderr = run_guard(
                ["--root", tree, "--registry", registry, "--json"]
            )

            self.assertEqual(code, 1, msg="stderr=%s stdout=%s" % (stderr, stdout))
            payload = json.loads(stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(payload["registry_size"], 1)
            self.assertGreaterEqual(len(payload["matches"]), 1)
            match = payload["matches"][0]
            self.assertEqual(match["path"], os.path.join(tree, "src", "leaky.py"))
            self.assertEqual(match["hash_prefix"], sha256_hex(INJECTED_TOKEN)[:12])
            self.assertNotIn(INJECTED_TOKEN, stdout)
            self.assertNotIn(INJECTED_TOKEN, stderr)

    def test_clean_tree_passes_with_zero_matches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [sha256_hex(INJECTED_TOKEN)])
            tree = os.path.join(tmp, "tree")
            write_file(tree, "src/clean.py", "value = 'nothing blocked here'\n")

            code, stdout, stderr = run_guard(
                ["--root", tree, "--registry", registry, "--json"]
            )

            self.assertEqual(code, 0, msg="stderr=%s stdout=%s" % (stderr, stdout))
            payload = json.loads(stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["matches"], [])
            self.assertEqual(payload["files_scanned"], 1)

    def test_malformed_registry_exits_two(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [INJECTED_TOKEN])
            tree = os.path.join(tmp, "tree")
            write_file(tree, "src/clean.py", "value = 1\n")

            code, stdout, stderr = run_guard(
                ["--root", tree, "--registry", registry]
            )

            self.assertEqual(code, 2, msg="stdout=%s stderr=%s" % (stdout, stderr))
            self.assertIn("entity_leak_guard", stderr)

    def test_quiet_mode_relies_on_exit_code_only(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = write_registry(tmp, [sha256_hex(INJECTED_TOKEN)])
            tree = os.path.join(tmp, "tree")
            write_file(tree, "src/leaky.md", "%s\n" % INJECTED_TOKEN)

            code, stdout, _ = run_guard(
                ["--root", tree, "--registry", registry, "--quiet"]
            )

            self.assertEqual(code, 1)
            self.assertEqual(stdout.strip(), "")


class RepositoryGateEndToEndTest(unittest.TestCase):
    """End-to-end: the committed registry against the real repository tree."""

    def test_repository_tree_is_clean_against_committed_registry(self) -> None:
        registry = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        self.assertTrue(
            os.path.isfile(registry),
            "committed blocked-hash registry is missing: %s" % registry,
        )

        code, stdout, stderr = run_guard(
            ["--root", REPO_ROOT, "--registry", registry, "--json"]
        )

        self.assertEqual(code, 0, msg="stderr=%s stdout=%s" % (stderr, stdout))
        payload = json.loads(stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertGreater(payload["files_scanned"], 0)


if __name__ == "__main__":
    unittest.main()
