#!/usr/bin/env python3
"""Falsification suite for the blind SHA-256 leak guard.

Doctrine (BARCAN-TAG-06, Popper D008 / Tarski T-schema):
  * A guard that only passes on a clean tree is not proven. Every test here
    tries to make the guard fail when it must, or to make it leak plaintext
    when it must not.
  * No plaintext blocked name is committed. Fixtures are generated at test
    time from a fixed seed string, so the repository never contains the
    token the guard is asked to catch.
  * Exit code is the gate: 0 clean, 1 leak, 2 usage/config error.

Run with:
    python3 -m unittest discover -s scripts/tests -v
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPTS_DIR = os.path.dirname(HERE)
REPO_ROOT = os.path.dirname(SCRIPTS_DIR)
GUARD = os.path.join(SCRIPTS_DIR, "entity_leak_guard.py")

if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A fixed seed string used to derive the injected blocked token. The token is
# never written to disk as a literal in this repository; it is computed here
# and only its SHA-256 digest is placed in the temporary registry.
SEED = "eneik-falsification-fixture-seed"


def injected_token() -> str:
    """Derive the plaintext token used for the injection fixture."""

    return "Blocked" + guard.sha256_hex(SEED)[:16]


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_guard(args) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD] + list(args),
        capture_output=True,
        text=True,
        check=False,
    )


class HashComparisonTest(unittest.TestCase):
    """Unit tests over the guard's hash comparison primitives."""

    def test_sha256_hex_is_lowercase_and_stable(self):
        first = guard.sha256_hex("abc")
        second = guard.sha256_hex("abc")
        self.assertEqual(first, second)
        self.assertEqual(first, first.lower())
        self.assertEqual(len(first), 64)

    def test_sha256_hex_matches_known_vector(self):
        # SHA-256("abc") is a published test vector, not a blocked name.
        self.assertEqual(
            guard.sha256_hex("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_normalise_hash_lowercases_and_strips(self):
        digest = guard.sha256_hex("value")
        self.assertEqual(guard.normalise_hash("  " + digest.upper() + "\n"), digest)

    def test_scan_line_records_match_without_plaintext(self):
        token = injected_token()
        blocked = {guard.sha256_hex(token)}
        report = guard.ScanReport(registry_size=len(blocked))

        guard.scan_line("prefix " + token + " suffix", blocked, "a.py", 7, report)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual("a.py", match.path)
        self.assertEqual(7, match.line)
        self.assertEqual(guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN], match.hash_prefix)
        self.assertNotIn(token, json.dumps(report.as_dict()))

    def test_scan_line_clean_when_token_absent(self):
        blocked = {guard.sha256_hex(injected_token())}
        report = guard.ScanReport(registry_size=len(blocked))

        guard.scan_line("nothing to see here", blocked, "a.py", 1, report)

        self.assertFalse(report.leaked)
        self.assertGreater(report.hashes_compared, 0)

    def test_adjacent_token_pairs_are_hashed(self):
        blocked = {guard.sha256_hex("alpha beta")}
        report = guard.ScanReport(registry_size=len(blocked))

        guard.scan_line("alpha beta", blocked, "a.py", 1, report)

        self.assertTrue(report.leaked)


class RegistryValidationTest(unittest.TestCase):
    """The registry must refuse anything that is not a SHA-256 digest."""

    def test_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["not-a-hash"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_short_hex_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["deadbeef"])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_non_hex_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self):
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(tempfile.gettempdir(), "does-not-exist.json"))

    def test_accepts_bare_list_and_object_forms(self):
        digest = guard.sha256_hex("value")
        with tempfile.TemporaryDirectory() as tmp:
            object_path = write_registry(tmp, [digest])
            self.assertEqual({digest}, guard.load_blocked_hashes(object_path))

            list_path = os.path.join(tmp, "list.json")
            with open(list_path, "w", encoding="utf-8") as handle:
                json.dump([digest], handle)
            self.assertEqual({digest}, guard.load_blocked_hashes(list_path))


class InjectedLeakTest(unittest.TestCase):
    """End-to-end: an injected blocked token must make the gate fail."""

    def test_injected_token_yields_nonzero_exit_and_hash_only_report(self):
        token = injected_token()
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            leaking = os.path.join(tree, "leaking.py")
            with open(leaking, "w", encoding="utf-8") as handle:
                handle.write("value = '" + token + "'\n")
            registry = write_registry(tmp, [guard.sha256_hex(token)])

            result = run_guard(["--root", tree, "--registry", registry, "--json"])

            self.assertEqual(1, result.returncode, result.stderr)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(1, len(payload["matches"]))
            match = payload["matches"][0]
            self.assertEqual(leaking, match["path"])
            self.assertEqual(guard.sha256_hex(token)[: guard.HASH_PREFIX_LEN], match["hash_prefix"])
            self.assertNotIn(token, result.stdout)
            self.assertNotIn(token, result.stderr)

    def test_clean_tree_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "clean.py"), "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing blocked here'\n")
            registry = write_registry(tmp, [guard.sha256_hex(injected_token())])

            result = run_guard(["--root", tree, "--registry", registry, "--json"])

            self.assertEqual(0, result.returncode, result.stderr)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual([], payload["matches"])

    def test_malformed_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            registry = write_registry(tmp, ["plaintext-name"])

            result = run_guard(["--root", tree, "--registry", registry])

            self.assertEqual(2, result.returncode)
            self.assertNotIn("plaintext-name", result.stdout)

    def test_quiet_mode_still_gates_on_exit_code(self):
        token = injected_token()
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "leaking.py"), "w", encoding="utf-8") as handle:
                handle.write(token + "\n")
            registry = write_registry(tmp, [guard.sha256_hex(token)])

            result = run_guard(["--root", tree, "--registry", registry, "--quiet"])

            self.assertEqual(1, result.returncode)
            self.assertEqual("", result.stdout.strip())


class RepositoryHygieneTest(unittest.TestCase):
    """The committed repository must not contain the injected plaintext."""

    def test_injected_token_is_not_committed(self):
        token = injected_token()
        for dirpath, dirnames, filenames in os.walk(REPO_ROOT):
            dirnames[:] = [d for d in dirnames if d not in guard.SKIPPED_DIRS]
            for filename in filenames:
                path = os.path.join(dirpath, filename)
                if not guard.is_scannable(path):
                    continue
                try:
                    with open(path, "r", encoding="utf-8", errors="replace") as handle:
                        if token in handle.read():
                            self.fail("injected token found in " + path)
                except OSError:
                    continue


if __name__ == "__main__":
    unittest.main()
