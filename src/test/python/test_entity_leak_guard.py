#!/usr/bin/env python3
"""Falsification and regression tests for scripts/entity_leak_guard.py.

BARCAN-TAG-06 (Popper D008): a green run on a clean tree is not proof of
correctness. These tests deliberately inject a blocked token into a seeded
tree and assert the guard fails, and that the report names only the hash
prefix and file path - never the plaintext token.

Run with:
    python3 -m unittest discover -s src/test/python -p 'test_*.py' -v
"""

from __future__ import annotations

import importlib.util
import io
import json
import os
import shutil
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout


REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    """Load scripts/entity_leak_guard.py as a module without installing it."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# A synthetic blocked token. It is generated inside the test, never committed
# as a plaintext blocked name in the repository, so the suite does not depend
# on any real blocked name existing on disk.
SYNTHETIC_BLOCKED_TOKEN = "zq-falsification-token-7f3a"


class GuardTestCase(unittest.TestCase):
    """Shared fixture helpers."""

    def setUp(self) -> None:
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-test-")
        self.addCleanup(shutil.rmtree, self.tmpdir, True)

    def write_registry(self, digests) -> str:
        path = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)
        return path

    def write_tree_file(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tmpdir, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path


class HashComparisonUnitTests(GuardTestCase):
    """Unit tests over the guard's hash comparison."""

    def test_sha256_hex_is_lowercase_hex_digest(self) -> None:
        digest = guard.sha256_hex("abc")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_sha256_hex_is_deterministic(self) -> None:
        self.assertEqual(guard.sha256_hex("same"), guard.sha256_hex("same"))
        self.assertNotEqual(guard.sha256_hex("a"), guard.sha256_hex("b"))

    def test_normalise_hash_lowercases_and_strips(self) -> None:
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_scan_line_records_match_for_blocked_token(self) -> None:
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix %s suffix" % SYNTHETIC_BLOCKED_TOKEN,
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
        self.assertEqual(
            match.hash_prefix, guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)[:12]
        )

    def test_scan_line_does_not_match_unblocked_token(self) -> None:
        blocked = {guard.sha256_hex("some-other-token")}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("harmless content", blocked, "fixture.py", 1, report)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_serialisation_carries_no_plaintext(self) -> None:
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(SYNTHETIC_BLOCKED_TOKEN, blocked, "fixture.py", 3, report)
        payload = json.dumps(report.as_dict())
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, payload)
        self.assertIn("hash_prefix", payload)

    def test_format_report_names_only_hash_and_path(self) -> None:
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(SYNTHETIC_BLOCKED_TOKEN, blocked, "fixture.py", 3, report)
        rendered = guard.format_report(report)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, rendered)
        self.assertIn("fixture.py:3", rendered)
        self.assertIn("hash_prefix=", rendered)
        self.assertIn("LEAK DETECTED", rendered)


class RegistryValidationUnitTests(GuardTestCase):
    """The registry must reject anything that is not a SHA-256 digest."""

    def test_loads_valid_digest_registry(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        path = self.write_registry([digest])
        self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_accepts_bare_list_registry(self) -> None:
        digest = guard.sha256_hex("x")
        path = os.path.join(self.tmpdir, "bare.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump([digest], handle)
        self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_rejects_plaintext_entry(self) -> None:
        path = self.write_registry([SYNTHETIC_BLOCKED_TOKEN])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_non_hex_digest(self) -> None:
        path = self.write_registry(["z" * 64])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(self.tmpdir, "absent.json"))

    def test_rejects_malformed_json(self) -> None:
        path = os.path.join(self.tmpdir, "broken.json")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write("{not json")
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)


class SeededLeakIntegrationTests(GuardTestCase):
    """Drive the guard CLI against a seeded leaking tree."""

    def test_cli_refuses_seeded_leaking_tree(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        registry = self.write_registry([digest])
        self.write_tree_file(
            "src/leaky.py",
            "# harmless header\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
        )

        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            exit_code = guard.main(
                ["--root", self.tmpdir, "--registry", registry]
            )

        self.assertNotEqual(exit_code, 0)
        self.assertEqual(exit_code, 1)
        output = stdout.getvalue()
        self.assertIn("LEAK DETECTED", output)
        self.assertIn("leaky.py", output)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, output)

    def test_cli_json_report_has_no_plaintext(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        registry = self.write_registry([digest])
        self.write_tree_file("docs/leak.md", "token: %s\n" % SYNTHETIC_BLOCKED_TOKEN)

        stdout = io.StringIO()
        with redirect_stdout(stdout):
            exit_code = guard.main(
                ["--root", self.tmpdir, "--registry", registry, "--json"]
            )

        self.assertEqual(exit_code, 1)
        payload = json.loads(stdout.getvalue())
        self.assertTrue(payload["leaked"])
        self.assertGreaterEqual(len(payload["matches"]), 1)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, stdout.getvalue())
        for match in payload["matches"]:
            self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})

    def test_cli_usage_error_returns_two(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            exit_code = guard.main(
                [
                    "--root",
                    self.tmpdir,
                    "--registry",
                    os.path.join(self.tmpdir, "absent.json"),
                ]
            )
        self.assertEqual(exit_code, 2)


class CleanTreeEndToEndTests(GuardTestCase):
    """End-to-end run on a clean tree: gate passes with zero matches."""

    def test_clean_tree_passes_with_zero_matches(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        registry = self.write_registry([digest])
        self.write_tree_file("src/clean.py", "print('nothing to see')\n")
        self.write_tree_file("docs/clean.md", "# clean\n")

        stdout = io.StringIO()
        with redirect_stdout(stdout):
            exit_code = guard.main(
                ["--root", self.tmpdir, "--registry", registry, "--json"]
            )

        self.assertEqual(exit_code, 0)
        payload = json.loads(stdout.getvalue())
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertEqual(payload["registry_size"], 1)
        self.assertGreaterEqual(payload["files_scanned"], 2)

    def test_skipped_directories_are_not_scanned(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        registry = self.write_registry([digest])
        self.write_tree_file(
            "node_modules/pkg/leak.js", "const x = '%s';\n" % SYNTHETIC_BLOCKED_TOKEN
        )

        stdout = io.StringIO()
        with redirect_stdout(stdout):
            exit_code = guard.main(
                ["--root", self.tmpdir, "--registry", registry, "--json"]
            )

        self.assertEqual(exit_code, 0)
        payload = json.loads(stdout.getvalue())
        self.assertFalse(payload["leaked"])


if __name__ == "__main__":
    unittest.main()
