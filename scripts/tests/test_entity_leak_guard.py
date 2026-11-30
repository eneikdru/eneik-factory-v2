#!/usr/bin/env python3
"""Falsification and regression suite for the blind entity leak guard.

Epistemic stance (BARCAN-TAG-06, Popper D008): a passing scan is only
meaningful if the guard is proven to FAIL when a leak is actually present.
Every test below therefore either injects a defect and asserts the gate
refuses, or asserts a precise invariant of the report shape.

Invariants under test:
  * An injected blocked token makes ``main`` return non-zero (1).
  * The report names only the file path, line and hash prefix - never the
    plaintext token.
  * A registry containing a plaintext (non-digest) entry is rejected with
    exit code 2 rather than silently loaded.
  * A clean tree returns 0 and reports zero matches.
  * No test relies on a plaintext blocked name existing in the repository:
    every blocked token is generated inside the test and only its SHA-256
    digest is written to the temporary registry.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys
import tempfile
import unittest

# Make ``scripts`` importable regardless of the working directory pytest/unittest
# is invoked from.
_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A synthetic token that exists only inside this test module. It is never a
# real blocked name and is never written to the repository; only its digest
# reaches the temporary registry.
INJECTED_TOKEN = "Zq7SyntheticLeakToken9x"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class _TempTree:
    """Context manager building a throwaway tree plus a throwaway registry."""

    def __init__(self, blocked_tokens):
        self._blocked_tokens = list(blocked_tokens)
        self._tmp = None
        self.root = None
        self.registry = None

    def __enter__(self):
        self._tmp = tempfile.TemporaryDirectory()
        base = self._tmp.name
        self.root = os.path.join(base, "tree")
        os.makedirs(self.root, exist_ok=True)
        self.registry = os.path.join(base, "blocked_hashes.json")
        payload = {
            "blocked_hashes": [_sha256(t) for t in self._blocked_tokens],
        }
        with open(self.registry, "w", encoding="utf-8") as handle:
            json.dump(payload, handle)
        return self

    def write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def __exit__(self, exc_type, exc, tb):
        self._tmp.cleanup()
        return False


class InjectedLeakFalsificationTest(unittest.TestCase):
    """Prove the gate fails when a blocked token is present."""

    def test_injected_token_makes_guard_exit_non_zero(self):
        with _TempTree([INJECTED_TOKEN]) as tree:
            tree.write("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)
            exit_code = guard.main(
                ["--root", tree.root, "--registry", tree.registry, "--quiet"]
            )
        self.assertEqual(exit_code, 1)

    def test_report_names_only_hash_prefix_and_path(self):
        with _TempTree([INJECTED_TOKEN]) as tree:
            leak_path = tree.write("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)
            report = guard.scan(
                tree.root, guard.load_blocked_hashes(tree.registry)
            )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, leak_path)
        self.assertEqual(match.hash_prefix, _sha256(INJECTED_TOKEN)[:guard.HASH_PREFIX_LEN])
        rendered = guard.format_report(report)
        self.assertIn(leak_path, rendered)
        self.assertIn(match.hash_prefix, rendered)
        # The plaintext token must never appear in the report.
        self.assertNotIn(INJECTED_TOKEN, rendered)

    def test_json_report_carries_no_plaintext(self):
        with _TempTree([INJECTED_TOKEN]) as tree:
            tree.write("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)
            report = guard.scan(
                tree.root, guard.load_blocked_hashes(tree.registry)
            )
        serialised = json.dumps(report.as_dict(), sort_keys=True)
        self.assertNotIn(INJECTED_TOKEN, serialised)
        self.assertIn("hash_prefix", serialised)

    def test_clean_tree_exits_zero_with_no_matches(self):
        with _TempTree([INJECTED_TOKEN]) as tree:
            tree.write("src/clean.py", "value = 'nothing to see'\n")
            exit_code = guard.main(
                ["--root", tree.root, "--registry", tree.registry, "--quiet"]
            )
            report = guard.scan(
                tree.root, guard.load_blocked_hashes(tree.registry)
            )
        self.assertEqual(exit_code, 0)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])


class RegistryValidationTest(unittest.TestCase):
    """Falsify the registry loader: it must refuse plaintext and malformed input."""

    def _write_registry(self, payload) -> str:
        tmp = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump(payload, tmp)
        finally:
            tmp.close()
        self.addCleanup(os.unlink, tmp.name)
        return tmp.name

    def test_plaintext_entry_is_rejected(self):
        path = self._write_registry({"blocked_hashes": ["not-a-digest"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_short_hex_entry_is_rejected(self):
        path = self._write_registry({"blocked_hashes": ["deadbeef"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_non_string_entry_is_rejected(self):
        path = self._write_registry({"blocked_hashes": [12345]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_missing_registry_returns_usage_error(self):
        exit_code = guard.main(
            ["--root", tempfile.gettempdir(), "--registry", "/nonexistent/registry.json", "--quiet"]
        )
        self.assertEqual(exit_code, 2)

    def test_valid_digest_registry_loads(self):
        digest = _sha256(INJECTED_TOKEN)
        path = self._write_registry({"blocked_hashes": [digest.upper()]})
        loaded = guard.load_blocked_hashes(path)
        self.assertEqual(loaded, {digest})


class RepositoryFixtureRegressionTest(unittest.TestCase):
    """The committed fixtures must scan clean against the committed registry."""

    def test_committed_registry_and_fixtures_are_clean(self):
        repo_root = os.path.dirname(_SCRIPTS_DIR)
        registry = os.path.join(
            repo_root, "docs", "factory-2.0", "blocked_hashes.json"
        )
        self.assertTrue(os.path.isfile(registry), registry)
        blocked = guard.load_blocked_hashes(registry)
        fixtures = os.path.join(repo_root, "docs", "factory-2.0")
        report = guard.scan(fixtures, blocked)
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])


if __name__ == "__main__":
    unittest.main()
