#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately try to break the guard rather than confirm it works
on a clean tree (BARCAN-TAG-06, Popper falsification):

  * a blocked digest injected into a fixture must produce exit code 1 and a
    report that names only the hash prefix and the file path;
  * the report must never contain the plaintext token that produced the hit;
  * a clean tree must produce exit code 0;
  * a malformed registry (plaintext smuggled in) must produce exit code 2.

Every fixture is written into a temporary directory at test time, so no
plaintext blocked name is ever committed to the repository.

Run with:
    python3 -m unittest discover -s scripts -p 'test_*.py' -v
"""

from __future__ import annotations

import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A synthetic token that exists only inside the test process. It is never
# written to a committed file; it is hashed and injected into temp fixtures.
INJECTED_TOKEN = "Zzq-Injected-Blocked-Token-4711"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def _write_registry(path: str, digests) -> None:
    _write(path, json.dumps({"blocked_hashes": list(digests)}, indent=2))


def _run_main(argv):
    """Invoke the guard's main() and capture stdout/stderr and exit code."""

    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_lowercase_64_chars(self):
        digest = guard.sha256_hex("abc")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertEqual(
            digest,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_normalise_hash_lowercases_and_strips(self):
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_candidate_tokens_include_adjacent_pairs(self):
        candidates = list(guard.iter_candidate_tokens("alpha beta"))
        self.assertIn("alpha", candidates)
        self.assertIn("beta", candidates)
        self.assertIn("alpha beta", candidates)

    def test_scan_line_records_match_without_plaintext(self):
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
        rendered = guard.format_report(report)
        self.assertNotIn(INJECTED_TOKEN, rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_clean_line_records_no_match(self):
        blocked = {guard.sha256_hex(INJECTED_TOKEN)}
        report = guard.ScanReport(registry_size=len(blocked))
        guard.scan_line("nothing to see here", blocked, "fixture.txt", 1, report)
        self.assertFalse(report.leaked)


class RegistryLoadingTest(unittest.TestCase):
    """The registry loader must refuse anything that is not a hex digest."""

    def test_plaintext_entry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, ["not-a-digest"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_missing_registry_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(os.path.join(tmp, "absent.json"))

    def test_valid_digests_are_loaded(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest.upper()])
            loaded = guard.load_blocked_hashes(registry)
            self.assertEqual(loaded, {digest})


class InjectedLeakTest(unittest.TestCase):
    """End-to-end: an injected blocked token must fail the gate."""

    def test_injected_token_yields_nonzero_exit_and_hash_only_report(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            root = os.path.join(tmp, "tree")
            _write(
                os.path.join(root, "src", "leaking.py"),
                "# harmless header\nvalue = '%s'\n" % INJECTED_TOKEN,
            )
            _write(os.path.join(root, "src", "clean.py"), "print('ok')\n")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])

            code, out, _err = _run_main(
                ["--root", root, "--registry", registry, "--json"]
            )

            self.assertEqual(code, 1, "guard must exit non-zero on a leak")
            payload = json.loads(out)
            self.assertTrue(payload["leaked"])
            self.assertEqual(payload["registry_size"], 1)
            self.assertEqual(len(payload["matches"]), 1)
            match = payload["matches"][0]
            self.assertTrue(match["path"].endswith("leaking.py"))
            self.assertEqual(match["hash_prefix"], digest[:12])
            self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
            self.assertNotIn(INJECTED_TOKEN, out)

    def test_clean_tree_exits_zero(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            root = os.path.join(tmp, "tree")
            _write(os.path.join(root, "src", "clean.py"), "print('ok')\n")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])

            code, out, _err = _run_main(
                ["--root", root, "--registry", registry, "--json"]
            )

            self.assertEqual(code, 0)
            payload = json.loads(out)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["matches"], [])

    def test_malformed_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = os.path.join(tmp, "tree")
            _write(os.path.join(root, "clean.py"), "print('ok')\n")
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, ["plaintext-name"])

            code, _out, err = _run_main(
                ["--root", root, "--registry", registry, "--quiet"]
            )

            self.assertEqual(code, 2)
            self.assertIn("entity_leak_guard", err)

    def test_quiet_mode_still_signals_leak_by_exit_code(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            root = os.path.join(tmp, "tree")
            _write(os.path.join(root, "leaking.md"), "%s\n" % INJECTED_TOKEN)
            registry = os.path.join(tmp, "blocked_hashes.json")
            _write_registry(registry, [digest])

            code, out, _err = _run_main(
                ["--root", root, "--registry", registry, "--quiet"]
            )

            self.assertEqual(code, 1)
            self.assertEqual(out, "")


class CommittedRegistryTest(unittest.TestCase):
    """The committed registry must stay hash-only and the repo must be clean."""

    def test_committed_registry_contains_only_digests(self):
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        registry = os.path.join(
            repo_root, "docs", "factory-2.0", "blocked_hashes.json"
        )
        if not os.path.isfile(registry):
            self.skipTest("committed registry not present in this checkout")
        loaded = guard.load_blocked_hashes(registry)
        for digest in loaded:
            self.assertEqual(len(digest), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in digest))


if __name__ == "__main__":
    unittest.main()
