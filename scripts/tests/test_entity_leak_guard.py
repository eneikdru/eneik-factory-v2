#!/usr/bin/env python3
"""Falsification and regression suite for the blind SHA-256 leak guard.

Design invariants (BARCAN-TAG-06):
  * Every test that asserts a leak is *injected* by the test itself, so the
    guard is proven to fail when it must, not only to pass when nothing is
    wrong (Popper, falsifiability).
  * No plaintext blocked name is ever committed. Fixtures derive the blocked
    digest at runtime from a token generated inside the test, so the
    repository contains no blocked name (Tarski: a PASS is true only when the
    real run produced it).
  * The exit code is the gate. Integration tests drive ``main()`` and assert
    on the returned exit code, never on a mocked scan.

Run with:
    python3 -m pytest scripts/tests/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

# Make ``scripts`` importable regardless of the working directory.
_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A token that is generated at test time and never written to the repository
# as a blocked name. It is only ever hashed.
INJECTED_TOKEN = "zq" + "x" * 10 + "fixture"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def _write_registry(path: str, digests) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class HashingTests(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_stable_and_lowercase(self) -> None:
        first = guard.sha256_hex("abc")
        second = guard.sha256_hex("abc")
        self.assertEqual(first, second)
        self.assertEqual(first, first.lower())
        self.assertEqual(len(first), 64)

    def test_sha256_hex_matches_known_vector(self) -> None:
        # SHA-256("abc") is a published, stable test vector.
        self.assertEqual(
            guard.sha256_hex("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_normalise_hash_lowercases_and_strips(self) -> None:
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_injected_token_is_detected_by_scan_line(self) -> None:
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(
            "prefix %s suffix" % INJECTED_TOKEN,
            blocked,
            "fixture.txt",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, guard.sha256_hex(INJECTED_TOKEN)[:12])

    def test_report_never_contains_plaintext(self) -> None:
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line(INJECTED_TOKEN, blocked, "fixture.txt", 1, report)
        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_clean_line_produces_no_match(self) -> None:
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "fixture.txt", 1, report)
        self.assertFalse(report.leaked)


class RegistryValidationTests(unittest.TestCase):
    """The registry must reject anything that is not a SHA-256 digest."""

    def test_missing_registry_raises(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes("/nonexistent/blocked_hashes.json")

    def test_plaintext_entry_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, ["not-a-hash"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_valid_digest_is_accepted(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest.upper()])
            loaded = guard.load_blocked_hashes(registry)
            self.assertEqual(loaded, {digest})

    def test_bare_list_registry_is_accepted(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump([digest], handle)
            self.assertEqual(guard.load_blocked_hashes(registry), {digest})


class GateExitCodeTests(unittest.TestCase):
    """Integration tests: the exit code is the gate."""

    def test_injected_leak_returns_non_zero(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "tree")
            _write(os.path.join(tree, "leaking.py"), "value = '%s'\n" % INJECTED_TOKEN)
            exit_code = guard.main(
                ["--root", tree, "--registry", registry, "--quiet"]
            )
            self.assertEqual(exit_code, 1)

    def test_clean_tree_returns_zero(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "tree")
            _write(os.path.join(tree, "clean.py"), "value = 'harmless'\n")
            exit_code = guard.main(
                ["--root", tree, "--registry", registry, "--quiet"]
            )
            self.assertEqual(exit_code, 0)

    def test_missing_registry_returns_config_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            exit_code = guard.main(
                [
                    "--root",
                    tmp,
                    "--registry",
                    os.path.join(tmp, "absent.json"),
                    "--quiet",
                ]
            )
            self.assertEqual(exit_code, 2)

    def test_json_report_names_only_hash_and_path(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "tree")
            _write(os.path.join(tree, "leaking.md"), "%s\n" % INJECTED_TOKEN)
            report = guard.scan(tree, guard.load_blocked_hashes(registry))
            payload = json.dumps(report.as_dict())
            self.assertNotIn(INJECTED_TOKEN, payload)
            self.assertTrue(report.leaked)
            self.assertEqual(report.matches[0].hash_prefix, digest[:12])


class RepositoryCleanlinessTests(unittest.TestCase):
    """The committed registry must hold digests only, never a plaintext name."""

    def test_committed_registry_contains_only_digests(self) -> None:
        registry_path = os.path.normpath(
            os.path.join(_SCRIPTS_DIR, "..", "docs", "factory-2.0", "blocked_hashes.json")
        )
        if not os.path.isfile(registry_path):
            self.skipTest("committed registry not present in this checkout")
        loaded = guard.load_blocked_hashes(registry_path)
        for digest in loaded:
            self.assertEqual(len(digest), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in digest))


if __name__ == "__main__":
    unittest.main()
