#!/usr/bin/env python3
"""Falsification and regression suite for the blind SHA-256 leak guard.

Epistemic stance (BARCAN-TAG-06, Popper D008): a green run on a clean tree
proves nothing. Every test here tries to make the guard FAIL when it must:

  * a blocked token injected into a fixture must produce a non-zero exit;
  * the report must name only the hash prefix and the file path, never the
    plaintext token;
  * a registry containing a plaintext name must be rejected outright;
  * a clean tree must pass with exit code 0.

No plaintext blocked name is ever written to the repository: fixtures are
generated inside a temporary directory at test time and the registry is built
from an in-memory SHA-256 digest of that generated token.
"""

from __future__ import annotations

import importlib.util
import json
import os
import sys
import tempfile
import unittest


# ---------------------------------------------------------------------------
# Import the guard module by path (scripts/ is not an installed package).
# ---------------------------------------------------------------------------

_HERE = os.path.dirname(os.path.abspath(__file__))
_GUARD_PATH = os.path.abspath(
    os.path.join(_HERE, "..", "entity_leak_guard.py")
)

_spec = importlib.util.spec_from_file_location("entity_leak_guard", _GUARD_PATH)
if _spec is None or _spec.loader is None:  # pragma: no cover - defensive
    raise ImportError("cannot load entity_leak_guard from %s" % _GUARD_PATH)
leak_guard = importlib.util.module_from_spec(_spec)
sys.modules.setdefault("entity_leak_guard", leak_guard)
_spec.loader.exec_module(leak_guard)


# A token that is deliberately NOT a real blocked name. It is generated here
# and only its digest is ever persisted, so the repository never contains a
# plaintext blocked name (Acceptance Criterion 4).
INJECTED_TOKEN = "Zq7FalsificationProbeToken"


def _write(path: str, text: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(text)


def _write_registry(path: str, digests) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_lowercase_64_chars(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_sha256_hex_is_deterministic(self) -> None:
        self.assertEqual(
            leak_guard.sha256_hex(INJECTED_TOKEN),
            leak_guard.sha256_hex(INJECTED_TOKEN),
        )

    def test_normalise_hash_lowercases_and_strips(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        self.assertEqual(
            leak_guard.normalise_hash("  %s  " % digest.upper()), digest
        )

    def test_scan_line_records_match_for_blocked_token(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        report = leak_guard.ScanReport(registry_size=1)
        leak_guard.scan_line(
            "value = %s" % INJECTED_TOKEN,
            {digest},
            "fixture.py",
            7,
            report,
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "fixture.py")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, digest[: leak_guard.HASH_PREFIX_LEN])

    def test_scan_line_ignores_unblocked_token(self) -> None:
        report = leak_guard.ScanReport(registry_size=1)
        leak_guard.scan_line(
            "value = harmless",
            {leak_guard.sha256_hex(INJECTED_TOKEN)},
            "fixture.py",
            1,
            report,
        )
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])

    def test_match_serialisation_carries_no_plaintext(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        report = leak_guard.ScanReport(registry_size=1)
        leak_guard.scan_line(
            INJECTED_TOKEN, {digest}, "fixture.py", 3, report
        )
        payload = json.dumps(report.as_dict())
        self.assertNotIn(INJECTED_TOKEN, payload)
        self.assertIn(digest[: leak_guard.HASH_PREFIX_LEN], payload)
        self.assertIn("fixture.py", payload)


class RegistryValidationTest(unittest.TestCase):
    """Unit tests over the registry's code validation."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmpdir = self._tmp.name

    def test_loads_valid_digest_registry(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        _write_registry(registry, [digest])
        self.assertEqual(leak_guard.load_blocked_hashes(registry), {digest})

    def test_accepts_bare_list_registry(self) -> None:
        digest = leak_guard.sha256_hex(INJECTED_TOKEN)
        registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(registry, "w", encoding="utf-8") as handle:
            json.dump([digest], handle)
        self.assertEqual(leak_guard.load_blocked_hashes(registry), {digest})

    def test_rejects_plaintext_entry(self) -> None:
        registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        _write_registry(registry, [INJECTED_TOKEN])
        with self.assertRaises(leak_guard.RegistryError):
            leak_guard.load_blocked_hashes(registry)

    def test_rejects_short_hex_entry(self) -> None:
        registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        _write_registry(registry, ["deadbeef"])
        with self.assertRaises(leak_guard.RegistryError):
            leak_guard.load_blocked_hashes(registry)

    def test_rejects_missing_registry(self) -> None:
        registry = os.path.join(self.tmpdir, "does-not-exist.json")
        with self.assertRaises(leak_guard.RegistryError):
            leak_guard.load_blocked_hashes(registry)

    def test_rejects_non_string_entry(self) -> None:
        registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        _write_registry(registry, [12345])
        with self.assertRaises(leak_guard.RegistryError):
            leak_guard.load_blocked_hashes(registry)


class GuardCliIntegrationTest(unittest.TestCase):
    """Integration tests driving the guard CLI against seeded trees."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmpdir = self._tmp.name
        self.root = os.path.join(self.tmpdir, "tree")
        os.makedirs(self.root, exist_ok=True)
        self.registry = os.path.join(self.tmpdir, "blocked_hashes.json")
        _write_registry(
            self.registry, [leak_guard.sha256_hex(INJECTED_TOKEN)]
        )

    def test_clean_tree_exits_zero(self) -> None:
        _write(os.path.join(self.root, "clean.py"), "print('hello')\n")
        exit_code = leak_guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(exit_code, 0)

    def test_injected_leak_exits_non_zero(self) -> None:
        _write(
            os.path.join(self.root, "leaking.py"),
            "token = '%s'\n" % INJECTED_TOKEN,
        )
        exit_code = leak_guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(exit_code, 1)

    def test_leak_report_names_only_hash_and_path(self) -> None:
        leaking_path = os.path.join(self.root, "leaking.py")
        _write(leaking_path, "token = '%s'\n" % INJECTED_TOKEN)

        report = leak_guard.scan(
            self.root, leak_guard.load_blocked_hashes(self.registry)
        )
        rendered = leak_guard.format_report(report)

        self.assertTrue(report.leaked)
        self.assertIn("leaking.py", rendered)
        self.assertIn(
            leak_guard.sha256_hex(INJECTED_TOKEN)[: leak_guard.HASH_PREFIX_LEN],
            rendered,
        )
        self.assertNotIn(INJECTED_TOKEN, rendered)

    def test_json_report_carries_no_plaintext(self) -> None:
        _write(
            os.path.join(self.root, "leaking.py"),
            "token = '%s'\n" % INJECTED_TOKEN,
        )
        report = leak_guard.scan(
            self.root, leak_guard.load_blocked_hashes(self.registry)
        )
        payload = json.dumps(report.as_dict())
        self.assertNotIn(INJECTED_TOKEN, payload)
        self.assertTrue(report.leaked)

    def test_malformed_registry_exits_two(self) -> None:
        _write(os.path.join(self.root, "clean.py"), "print('hello')\n")
        _write_registry(self.registry, [INJECTED_TOKEN])
        exit_code = leak_guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(exit_code, 2)

    def test_skipped_directories_are_not_scanned(self) -> None:
        _write(
            os.path.join(self.root, ".eneik", "leaking.py"),
            "token = '%s'\n" % INJECTED_TOKEN,
        )
        exit_code = leak_guard.main(
            ["--root", self.root, "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(exit_code, 0)


if __name__ == "__main__":
    unittest.main()
