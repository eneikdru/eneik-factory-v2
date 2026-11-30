#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

These tests deliberately try to break the guard rather than confirm it works:

  * inject a blocked token into a fixture tree and assert the guard exits
    non-zero and reports only a hash prefix plus a file path;
  * assert the guard never echoes the plaintext token it matched;
  * assert a clean tree exits zero with zero matches;
  * assert a malformed registry (plaintext smuggled in) is refused with the
    usage/config exit code 2.

No plaintext blocked name is committed. The blocked token is constructed at
runtime inside the test and only its SHA-256 digest is written to a temporary
registry file, so the repository never contains a plaintext blocked name.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(args, cwd=None):
    """Invoke the guard as a subprocess so the exit code is the real gate."""

    return subprocess.run(
        [sys.executable, GUARD] + list(args),
        cwd=cwd or REPO_ROOT,
        capture_output=True,
        text=True,
    )


class BlockedTokenInjectionTest(unittest.TestCase):
    """A blocked token injected into a fixture must make the gate refuse."""

    def setUp(self):
        # Constructed at runtime; never committed as plaintext.
        self.blocked_token = "Zq" + "x9" + "Blocked" + "Fixture" + "Token"
        self.blocked_digest = sha256_hex(self.blocked_token)
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = self.tmp.name

        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.blocked_digest]}, handle)

        self.tree = os.path.join(self.root, "tree")
        os.makedirs(self.tree)

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tree, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_token_causes_non_zero_exit(self):
        self._write("src/leaky.py", "value = '%s'\n" % self.blocked_token)

        result = run_guard(["--root", self.tree, "--registry", self.registry_path])

        self.assertEqual(
            result.returncode,
            1,
            "guard must exit 1 when a blocked token is present; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )

    def test_report_names_only_hash_prefix_and_path(self):
        leaky_path = self._write("src/leaky.py", "value = '%s'\n" % self.blocked_token)

        result = run_guard(["--root", self.tree, "--registry", self.registry_path])

        self.assertEqual(result.returncode, 1)
        self.assertIn(leaky_path, result.stdout, "report must name the leaking file path")
        self.assertIn(
            self.blocked_digest[:12],
            result.stdout,
            "report must name the matched hash prefix",
        )
        self.assertNotIn(
            self.blocked_token,
            result.stdout,
            "report must never echo the plaintext blocked token",
        )
        self.assertNotIn(
            self.blocked_token,
            result.stderr,
            "stderr must never echo the plaintext blocked token",
        )

    def test_json_report_carries_no_plaintext(self):
        self._write("docs/leak.md", "mention %s here\n" % self.blocked_token)

        result = run_guard(
            ["--root", self.tree, "--registry", self.registry_path, "--json"]
        )

        self.assertEqual(result.returncode, 1)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(match["hash_prefix"], self.blocked_digest[:12])
        self.assertIn("path", match)
        self.assertNotIn(self.blocked_token, result.stdout)

    def test_clean_tree_exits_zero_with_no_matches(self):
        self._write("src/clean.py", "value = 'nothing to see here'\n")

        result = run_guard(
            ["--root", self.tree, "--registry", self.registry_path, "--json"]
        )

        self.assertEqual(result.returncode, 0)
        payload = json.loads(result.stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertEqual(payload["registry_size"], 1)

    def test_plaintext_registry_is_refused(self):
        bad_registry = os.path.join(self.root, "bad_registry.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.blocked_token]}, handle)
        self._write("src/clean.py", "value = 1\n")

        result = run_guard(["--root", self.tree, "--registry", bad_registry])

        self.assertEqual(
            result.returncode,
            2,
            "a registry containing a non-digest entry must be refused as a config error",
        )

    def test_missing_registry_is_refused(self):
        missing = os.path.join(self.root, "does-not-exist.json")
        self._write("src/clean.py", "value = 1\n")

        result = run_guard(["--root", self.tree, "--registry", missing])

        self.assertEqual(result.returncode, 2)


class CommittedRegistryTest(unittest.TestCase):
    """The committed registry must stay digest-only and the repo must be clean."""

    def test_committed_registry_holds_only_digests(self):
        registry_path = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
        with open(registry_path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)

        entries = payload.get("blocked_hashes", [])
        self.assertIsInstance(entries, list)
        for entry in entries:
            self.assertIsInstance(entry, str)
            self.assertEqual(len(entry), 64, "registry entries must be SHA-256 digests")
            self.assertTrue(
                all(c in "0123456789abcdef" for c in entry.lower()),
                "registry entries must be lowercase hex digests",
            )

    def test_repository_scan_is_clean(self):
        result = run_guard(["--root", REPO_ROOT, "--json"])

        self.assertEqual(
            result.returncode,
            0,
            "the committed repository must pass the leak gate; stdout=%r" % result.stdout,
        )
        payload = json.loads(result.stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])


if __name__ == "__main__":
    unittest.main()
