#!/usr/bin/env python3
"""Unit and end-to-end tests for the blind SHA-256 entity leak guard.

Test pyramid (BARCAN-TAG-06):
  * unit        - pure hashing, token extraction, registry parsing, exit-code mapping
  * integration - registry + scan integration over a seeded fixture tree
  * end-to-end  - the real CLI executed as a subprocess on a leaking repository

Every test is deterministic: the salt is fixed, digests are computed from fixed
inputs, and no clock or RNG feeds any asserted value. The falsification case
injects a blocked token into a fixture tree and asserts the guard catches it -
a suite that only ever scans clean trees proves nothing (Popper D008).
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


# Fixed, non-secret test salt. The production salt is supplied via the
# environment and is never committed; tests must not depend on it.
TEST_SALT = "test-salt-0000"


def salted_digest(value: str, salt: str = TEST_SALT) -> str:
    """Digest of ``salt + value`` using the guard's own hashing primitive."""

    return guard.sha256_hex(salt + value)


class HashingUnitTest(unittest.TestCase):
    """Pure hashing logic: deterministic, salted, lowercase hex."""

    def test_sha256_hex_is_lowercase_64_char_hex(self) -> None:
        digest = guard.sha256_hex("ENT-001")
        self.assertEqual(64, len(digest))
        self.assertEqual(digest, digest.lower())
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_sha256_hex_is_deterministic(self) -> None:
        self.assertEqual(guard.sha256_hex("ENT-001"), guard.sha256_hex("ENT-001"))

    def test_salted_digest_differs_from_unsalted(self) -> None:
        self.assertNotEqual(
            salted_digest("ENT-001"),
            guard.sha256_hex("ENT-001"),
            "a salted digest must not equal the unsalted digest",
        )

    def test_different_salts_produce_different_digests(self) -> None:
        self.assertNotEqual(
            salted_digest("ENT-001", "salt-a"),
            salted_digest("ENT-001", "salt-b"),
        )

    def test_normalise_hash_lowercases_and_trims(self) -> None:
        digest = guard.sha256_hex("ENT-001")
        self.assertEqual(digest, guard.normalise_hash("  " + digest.upper() + "\n"))


class TokenExtractionUnitTest(unittest.TestCase):
    """Candidate extraction: single tokens and adjacent pairs."""

    def test_extracts_single_tokens(self) -> None:
        self.assertEqual(["ENT", "001"], list(guard.iter_candidate_tokens("ENT-001")))

    def test_extracts_adjacent_token_pairs(self) -> None:
        candidates = list(guard.iter_candidate_tokens("alpha beta"))
        self.assertIn("alpha beta", candidates)

    def test_ignores_single_character_runs(self) -> None:
        self.assertEqual([], list(guard.iter_candidate_tokens("a b c")))

    def test_empty_line_yields_no_candidates(self) -> None:
        self.assertEqual([], list(guard.iter_candidate_tokens("")))


class RegistryParsingUnitTest(unittest.TestCase):
    """Registry loading: accepted shapes and malformed-line handling."""

    def _write_registry(self, payload: object) -> str:
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".json", delete=False, encoding="utf-8"
        )
        with handle:
            json.dump(payload, handle)
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_loads_object_form(self) -> None:
        digest = guard.sha256_hex("ENT-001")
        path = self._write_registry({"blocked_hashes": [digest]})
        self.assertEqual({digest}, guard.load_blocked_hashes(path))

    def test_loads_bare_list_form(self) -> None:
        digest = guard.sha256_hex("ENT-001")
        path = self._write_registry([digest])
        self.assertEqual({digest}, guard.load_blocked_hashes(path))

    def test_missing_registry_raises(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes("/nonexistent/blocked_hashes.json")

    def test_malformed_json_raises(self) -> None:
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".json", delete=False, encoding="utf-8"
        )
        with handle:
            handle.write("{not json")
        self.addCleanup(os.unlink, handle.name)
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(handle.name)

    def test_plaintext_entry_is_rejected(self) -> None:
        path = self._write_registry({"blocked_hashes": ["Real Person Name"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_short_hex_entry_is_rejected(self) -> None:
        path = self._write_registry({"blocked_hashes": ["deadbeef"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_non_string_entry_is_rejected(self) -> None:
        path = self._write_registry({"blocked_hashes": [123]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_non_list_blocked_hashes_is_rejected(self) -> None:
        path = self._write_registry({"blocked_hashes": "nope"})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)


class ScanIntegrationTest(unittest.TestCase):
    """Registry + scan integration over a seeded fixture tree."""

    def setUp(self) -> None:
        self.root = tempfile.mkdtemp(prefix="leak-guard-fixture-")
        self.addCleanup(self._cleanup)

    def _cleanup(self) -> None:
        for dirpath, dirnames, filenames in os.walk(self.root, topdown=False):
            for name in filenames:
                os.unlink(os.path.join(dirpath, name))
            for name in dirnames:
                os.rmdir(os.path.join(dirpath, name))
        os.rmdir(self.root)

    def _write(self, relative: str, content: str) -> str:
        path = os.path.join(self.root, relative)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_clean_tree_produces_no_matches(self) -> None:
        self._write("src/clean.py", "print('ENT-001')\n")
        blocked = {salted_digest("ENT-001")}
        report = guard.scan(self.root, blocked)
        self.assertFalse(report.leaked)
        self.assertEqual(0, len(report.matches))
        self.assertGreater(report.files_scanned, 0)

    def test_seeded_blocked_token_is_detected_with_line_number(self) -> None:
        self._write("src/leak.py", "line one\nENT-001\nline three\n")
        blocked = {salted_digest("ENT-001")}
        report = guard.scan(self.root, blocked)
        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        self.assertEqual(2, report.matches[0].line)

    def test_match_carries_no_plaintext(self) -> None:
        self._write("src/leak.py", "ENT-001\n")
        blocked = {salted_digest("ENT-001")}
        report = guard.scan(self.root, blocked)
        rendered = guard.format_report(report)
        self.assertNotIn("ENT-001", rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_binary_and_skipped_directories_are_not_scanned(self) -> None:
        self._write("node_modules/pkg/index.js", "ENT-001\n")
        self._write("src/image.png", "ENT-001\n")
        blocked = {salted_digest("ENT-001")}
        report = guard.scan(self.root, blocked)
        self.assertFalse(report.leaked)

    def test_malformed_utf8_line_does_not_abort_scan(self) -> None:
        path = os.path.join(self.root, "src", "binaryish.py")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(b"\xff\xfe ENT-001\n")
        blocked = {salted_digest("ENT-001")}
        report = guard.scan(self.root, blocked)
        self.assertTrue(report.leaked, "replacement-decoded line must still be scanned")


class ExitCodeMappingTest(unittest.TestCase):
    """Exit-code mapping: 0 clean, 1 leak, 2 config error."""

    def setUp(self) -> None:
        self.root = tempfile.mkdtemp(prefix="leak-guard-exit-")
        self.addCleanup(self._cleanup)

    def _cleanup(self) -> None:
        for dirpath, dirnames, filenames in os.walk(self.root, topdown=False):
            for name in filenames:
                os.unlink(os.path.join(dirpath, name))
            for name in dirnames:
                os.rmdir(os.path.join(dirpath, name))
        os.rmdir(self.root)

    def _registry(self, digests: list) -> str:
        path = os.path.join(self.root, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": digests}, handle)
        return path

    def test_clean_scan_returns_zero(self) -> None:
        registry = self._registry([])
        code = guard.main(["--root", self.root, "--registry", registry, "--quiet"])
        self.assertEqual(0, code)

    def test_leak_returns_one(self) -> None:
        with open(os.path.join(self.root, "leak.py"), "w", encoding="utf-8") as handle:
            handle.write("ENT-001\n")
        registry = self._registry([salted_digest("ENT-001")])
        code = guard.main(["--root", self.root, "--registry", registry, "--quiet"])
        self.assertEqual(1, code)

    def test_missing_registry_returns_two(self) -> None:
        code = guard.main(
            ["--root", self.root, "--registry", "/nonexistent/x.json", "--quiet"]
        )
        self.assertEqual(2, code)

    def test_plaintext_registry_returns_two(self) -> None:
        registry = self._registry(["Real Person Name"])
        code = guard.main(["--root", self.root, "--registry", registry, "--quiet"])
        self.assertEqual(2, code)


class EndToEndOperatorJourneyTest(unittest.TestCase):
    """The real CLI, executed as a subprocess, on a repository containing a leak."""

    def setUp(self) -> None:
        self.root = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        self.addCleanup(self._cleanup)
        self.script = os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py"
        )

    def _cleanup(self) -> None:
        for dirpath, dirnames, filenames in os.walk(self.root, topdown=False):
            for name in filenames:
                os.unlink(os.path.join(dirpath, name))
            for name in dirnames:
                os.rmdir(os.path.join(dirpath, name))
        os.rmdir(self.root)

    def _run(self, registry: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, self.script, "--root", self.root, "--registry", registry],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leaking_repository_aborts_and_reports_file_and_line_without_value(self) -> None:
        with open(os.path.join(self.root, "leak.py"), "w", encoding="utf-8") as handle:
            handle.write("first\nENT-001\n")
        registry = os.path.join(self.root, "blocked_hashes.json")
        with open(registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [salted_digest("ENT-001")]}, handle)

        result = self._run(registry)

        self.assertEqual(1, result.returncode, "a leak must abort the run before commit")
        self.assertIn("leak.py:2", result.stdout, "offending file and line must be shown")
        self.assertNotIn("ENT-001", result.stdout, "the blocked value must never be printed")
        self.assertNotIn("ENT-001", result.stderr, "the blocked value must never be printed")

    def test_clean_repository_allows_the_run(self) -> None:
        with open(os.path.join(self.root, "clean.py"), "w", encoding="utf-8") as handle:
            handle.write("print('ENT-001')\n")
        registry = os.path.join(self.root, "blocked_hashes.json")
        with open(registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": []}, handle)

        result = self._run(registry)

        self.assertEqual(0, result.returncode)
        self.assertIn("result: CLEAN", result.stdout)


if __name__ == "__main__":
    unittest.main()
