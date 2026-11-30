#!/usr/bin/env python3
"""Falsification suite for scripts/entity_leak_guard.py.

Design intent (BARCAN-TAG-06, Popper D008): the guard is only proven when it
is made to FAIL on purpose. Every test here either injects a leak into a
throw-away fixture tree or feeds the guard a malformed registry, and asserts
the guard refuses. A green run of the guard on a clean tree is asserted too,
but only as the control arm of the falsification.

No plaintext blocked name is ever committed: fixture tokens are generated at
test time inside a temporary directory and the registry is built from their
SHA-256 digests.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))

import entity_leak_guard as guard  # noqa: E402


# A synthetic token that exists only inside the test process. It is never
# written to a tracked file; it is written only into temporary directories.
SYNTHETIC_BLOCKED_TOKEN = "Zq7FalsificationProbeToken"


def _write(path: str, text: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(text)


def _write_registry(path: str, digests) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


class HashComparisonTest(unittest.TestCase):
    """Unit level: the hash comparison itself must fire on an injected token."""

    def test_sha256_hex_is_stable_and_lowercase(self):
        digest = guard.sha256_hex("abc")
        self.assertEqual(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            digest,
        )
        self.assertEqual(digest, digest.lower())

    def test_scan_reports_injected_token_as_match(self):
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.py")
            _write(target, "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN)

            report = guard.scan(tmp, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual(target, match.path)
        self.assertEqual(1, match.line)
        self.assertEqual(
            guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)[: guard.HASH_PREFIX_LEN],
            match.hash_prefix,
        )

    def test_match_payload_carries_no_plaintext(self):
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.md")
            _write(target, "see %s here\n" % SYNTHETIC_BLOCKED_TOKEN)
            report = guard.scan(tmp, blocked)

        rendered = guard.format_report(report)
        serialised = json.dumps(report.as_dict())
        for payload in (rendered, serialised):
            self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, payload)
            self.assertIn(target, payload)

    def test_clean_tree_reports_no_match(self):
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        with tempfile.TemporaryDirectory() as tmp:
            _write(os.path.join(tmp, "clean.py"), "value = 'nothing to see'\n")
            report = guard.scan(tmp, blocked)

        self.assertFalse(report.leaked)
        self.assertEqual(1, report.files_scanned)
        self.assertGreater(report.hashes_compared, 0)

    def test_adjacent_token_pair_is_hashed(self):
        blocked = {guard.sha256_hex("alpha beta")}
        with tempfile.TemporaryDirectory() as tmp:
            _write(os.path.join(tmp, "pair.txt"), "alpha beta\n")
            report = guard.scan(tmp, blocked)

        self.assertTrue(report.leaked)


class RegistryValidationTest(unittest.TestCase):
    """The registry must refuse anything that is not a SHA-256 digest."""

    def test_plaintext_registry_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [SYNTHETIC_BLOCKED_TOKEN])

            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_valid_registry_loads_normalised(self):
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest.upper()])

            loaded = guard.load_blocked_hashes(registry)

        self.assertEqual({digest}, loaded)


class GuardProcessIntegrationTest(unittest.TestCase):
    """Integration level: drive the guard as a subprocess and read its exit code."""

    def _run(self, root: str, registry: str, *extra: str) -> subprocess.CompletedProcess:
        command = [
            sys.executable,
            GUARD,
            "--root",
            root,
            "--registry",
            registry,
            *extra,
        ]
        return subprocess.run(
            command,
            capture_output=True,
            text=True,
            timeout=120,
            check=False,
        )

    def test_seeded_leaking_tree_exits_non_zero(self):
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])
            _write(
                os.path.join(tree, "src", "leak.java"),
                "class Leak { String s = \"%s\"; }\n" % SYNTHETIC_BLOCKED_TOKEN,
            )

            result = self._run(tree, registry)

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("LEAK DETECTED", result.stdout)
        self.assertIn("leak.java", result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stderr)

    def test_seeded_leaking_tree_json_report_names_only_hash_and_path(self):
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])
            _write(
                os.path.join(tree, "notes.md"),
                "line one\nline two %s\n" % SYNTHETIC_BLOCKED_TOKEN,
            )

            result = self._run(tree, registry, "--json")

        self.assertEqual(1, result.returncode, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        match = payload["matches"][0]
        self.assertEqual(2, match["line"])
        self.assertEqual(digest[: guard.HASH_PREFIX_LEN], match["hash_prefix"])
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stdout)

    def test_clean_tree_exits_zero(self):
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])
            _write(os.path.join(tree, "clean.py"), "print('ok')\n")

            result = self._run(tree, registry)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_malformed_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [SYNTHETIC_BLOCKED_TOKEN])
            _write(os.path.join(tree, "clean.py"), "print('ok')\n")

            result = self._run(tree, registry)

        self.assertEqual(2, result.returncode)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stderr)


class RepositoryCleanlinessTest(unittest.TestCase):
    """AC4: no test may depend on a plaintext blocked name in the repository."""

    def test_repository_registry_holds_only_digests(self):
        registry_path = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        if not os.path.isfile(registry_path):
            self.skipTest("blocked-hash registry not present in this checkout")

        loaded = guard.load_blocked_hashes(registry_path)
        for digest in loaded:
            self.assertEqual(64, len(digest))
            self.assertEqual(digest, digest.lower())

    def test_synthetic_token_is_not_present_in_repository(self):
        blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
        report = guard.scan(REPO_ROOT, blocked)
        self.assertFalse(
            report.leaked,
            "the synthetic probe token must never be committed to the repository",
        )


if __name__ == "__main__":
    unittest.main()
