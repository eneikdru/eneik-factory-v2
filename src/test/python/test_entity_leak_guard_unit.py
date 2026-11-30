"""Unit tests for the blind SHA-256 leak guard (BARCAN-TAG-06).

Covers the pure logic only: hashing, token extraction, registry loading and
exit-code mapping. Includes an explicit falsification case: a token is
injected into a scanned file and the guard must catch it.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


class HashingTests(unittest.TestCase):
    def test_sha256_hex_matches_hashlib(self):
        self.assertEqual(
            guard.sha256_hex("ENT-001"),
            hashlib.sha256(b"ENT-001").hexdigest(),
        )

    def test_sha256_hex_is_lowercase_hex(self):
        digest = guard.sha256_hex("SLOT-00")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_normalise_hash_strips_and_lowercases(self):
        raw = "  " + "A" * 64 + "  "
        self.assertEqual(guard.normalise_hash(raw), "a" * 64)


class TokenExtractionTests(unittest.TestCase):
    def test_single_tokens_are_yielded(self):
        tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
        self.assertIn("alpha", tokens)
        self.assertIn("beta", tokens)
        self.assertIn("gamma", tokens)

    def test_adjacent_pairs_are_yielded(self):
        tokens = list(guard.iter_candidate_tokens("alpha beta"))
        self.assertIn("alpha beta", tokens)

    def test_short_fragments_are_ignored(self):
        tokens = list(guard.iter_candidate_tokens("a b c"))
        self.assertEqual(tokens, [])

    def test_separator_joined_name_is_reachable(self):
        # A blocked name containing a space must be reachable via the pair.
        line = "prefix Real Name suffix"
        tokens = list(guard.iter_candidate_tokens(line))
        self.assertIn("Real Name", tokens)


class RegistryLoadingTests(unittest.TestCase):
    def _write(self, payload) -> str:
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump(payload, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_loads_object_form(self):
        digest = guard.sha256_hex("ENT-001")
        path = self._write({"blocked_hashes": [digest]})
        self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_loads_bare_list_form(self):
        digest = guard.sha256_hex("ENT-002")
        path = self._write([digest])
        self.assertEqual(guard.load_blocked_hashes(path), {digest})

    def test_rejects_plaintext_entry(self):
        path = self._write({"blocked_hashes": ["Real Name"]})
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_rejects_missing_file(self):
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes("/nonexistent/blocked_hashes.json")

    def test_rejects_malformed_json(self):
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            handle.write("{not valid json")
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(handle.name)


class ExitCodeMappingTests(unittest.TestCase):
    def _registry(self, digests) -> str:
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump({"blocked_hashes": list(digests)}, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_clean_tree_returns_zero(self):
        with tempfile.TemporaryDirectory() as root:
            Path(root, "clean.py").write_text("print('hello')\n", encoding="utf-8")
            registry = self._registry([guard.sha256_hex("ENT-999")])
            code = guard.main(
                ["--root", root, "--registry", registry, "--quiet"]
            )
            self.assertEqual(code, 0)

    def test_leak_returns_one(self):
        with tempfile.TemporaryDirectory() as root:
            Path(root, "leak.py").write_text("ENT-001\n", encoding="utf-8")
            registry = self._registry([guard.sha256_hex("ENT-001")])
            code = guard.main(
                ["--root", root, "--registry", registry, "--quiet"]
            )
            self.assertEqual(code, 1)

    def test_missing_registry_returns_two(self):
        with tempfile.TemporaryDirectory() as root:
            code = guard.main(
                [
                    "--root",
                    root,
                    "--registry",
                    "/nonexistent/blocked_hashes.json",
                    "--quiet",
                ]
            )
            self.assertEqual(code, 2)


class FalsificationTests(unittest.TestCase):
    """Popper: actively try to break the guard, not just observe it pass."""

    def test_injected_token_is_caught(self):
        injected = "ENT-042"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "injected.py").write_text(
                "# harmless comment\nvalue = '%s'\n" % injected,
                encoding="utf-8",
            )
            registry = self._registry([guard.sha256_hex(injected)])
            report = guard.scan(root, guard.load_blocked_hashes(registry))
            self.assertTrue(report.leaked)
            self.assertEqual(len(report.matches), 1)
            self.assertEqual(report.matches[0].line, 2)

    def test_injected_token_in_adjacent_pair_is_caught(self):
        injected = "Real Name"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "injected.md").write_text(
                "see Real Name here\n", encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex(injected)])
            report = guard.scan(root, guard.load_blocked_hashes(registry))
            self.assertTrue(report.leaked)

    def test_report_never_contains_plaintext(self):
        injected = "ENT-042"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "injected.py").write_text(
                "value = '%s'\n" % injected, encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex(injected)])
            report = guard.scan(root, guard.load_blocked_hashes(registry))
            rendered = guard.format_report(report)
            self.assertNotIn(injected, rendered)
            self.assertIn("hash_prefix=", rendered)

    def _registry(self, digests) -> str:
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump({"blocked_hashes": list(digests)}, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name


if __name__ == "__main__":
    unittest.main()
