#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Doctrine (BARCAN-TAG-06, Popper D008): a guard that is only shown to pass on a
clean tree has not been tested. Every test here tries to make the guard fail:
inject a blocked digest, corrupt the registry, point it at a leaking tree, and
assert the gate refuses.

Determinism: the injected token is a fixed literal defined in this module and
hashed at test time. No randomness, no wall clock, no network. The literal is
not a real blocked name and is never written to the repository as a fixture
file - it is materialised into a temporary directory per test.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# A synthetic token used only inside temporary fixtures. It is not a real
# blocked entity name; it exists so the guard has something to catch.
INJECTED_TOKEN = "zzq-injected-leak-token-4711"


def sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_guard(root: str, registry: str, extra_args=None):
    argv = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra_args:
        argv.extend(extra_args)
    return subprocess.run(
        argv,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
        check=False,
    )


class GuardFalsificationTest(unittest.TestCase):
    """Each test attempts to falsify a specific guard guarantee."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = self._tmp.name

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_injected_blocked_token_is_caught_with_non_zero_exit(self) -> None:
        """A blocked digest present in a scanned file must fail the gate."""
        registry = write_registry(self.tmp, [sha256_hex(INJECTED_TOKEN)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        leaking = os.path.join(tree, "leaking.py")
        with open(leaking, "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % INJECTED_TOKEN)

        result = run_guard(tree, registry)

        self.assertEqual(
            result.returncode,
            1,
            "guard must exit 1 on a leak; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )
        self.assertIn("LEAK DETECTED", result.stdout)
        self.assertIn("leaking.py", result.stdout)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        """The report must never echo the plaintext blocked name."""
        registry = write_registry(self.tmp, [sha256_hex(INJECTED_TOKEN)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        with open(os.path.join(tree, "leaking.py"), "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % INJECTED_TOKEN)

        result = run_guard(tree, registry)

        self.assertEqual(result.returncode, 1)
        self.assertNotIn(
            INJECTED_TOKEN,
            result.stdout,
            "report must not contain the plaintext blocked name",
        )
        self.assertNotIn(INJECTED_TOKEN, result.stderr)
        self.assertIn(sha256_hex(INJECTED_TOKEN)[:12], result.stdout)

    def test_json_report_is_machine_readable_and_plaintext_free(self) -> None:
        registry = write_registry(self.tmp, [sha256_hex(INJECTED_TOKEN)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        with open(os.path.join(tree, "leaking.py"), "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % INJECTED_TOKEN)

        result = run_guard(tree, registry, ["--json"])

        self.assertEqual(result.returncode, 1)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(payload["registry_size"], 1)
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(match["path"], os.path.join(tree, "leaking.py"))
        self.assertEqual(match["hash_prefix"], sha256_hex(INJECTED_TOKEN)[:12])
        self.assertNotIn(INJECTED_TOKEN, result.stdout)

    def test_clean_tree_exits_zero(self) -> None:
        """The complement: with no blocked digest present the gate passes."""
        registry = write_registry(self.tmp, [sha256_hex(INJECTED_TOKEN)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        with open(os.path.join(tree, "clean.py"), "w", encoding="utf-8") as handle:
            handle.write("value = 'nothing to see here'\n")

        result = run_guard(tree, registry)

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_plaintext_registry_entry_is_rejected(self) -> None:
        """A registry holding a plaintext name is a config error, not a pass."""
        registry = write_registry(self.tmp, [INJECTED_TOKEN])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)

        result = run_guard(tree, registry)

        self.assertEqual(
            result.returncode,
            2,
            "a non-digest registry entry must fail loudly; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )

    def test_missing_registry_is_a_config_error(self) -> None:
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        missing = os.path.join(self.tmp, "does-not-exist.json")

        result = run_guard(tree, missing)

        self.assertEqual(result.returncode, 2)

    def test_adjacent_token_pair_matches_separated_name(self) -> None:
        """A blocked name containing a space must still be caught."""
        spaced = "alpha beta"
        registry = write_registry(self.tmp, [sha256_hex(spaced)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(tree)
        with open(os.path.join(tree, "leaking.md"), "w", encoding="utf-8") as handle:
            handle.write("the alpha beta pair appears here\n")

        result = run_guard(tree, registry)

        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)

    def test_binary_and_skipped_directories_are_not_scanned(self) -> None:
        """node_modules and .eneik must not be walked."""
        registry = write_registry(self.tmp, [sha256_hex(INJECTED_TOKEN)])
        tree = os.path.join(self.tmp, "tree")
        os.makedirs(os.path.join(tree, "node_modules"))
        os.makedirs(os.path.join(tree, ".eneik"))
        for sub in ("node_modules", ".eneik"):
            with open(
                os.path.join(tree, sub, "leaking.py"), "w", encoding="utf-8"
            ) as handle:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)

        result = run_guard(tree, registry)

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


class RepositoryCleanTreeTest(unittest.TestCase):
    """End-to-end: the committed repository must scan clean."""

    def test_repository_scans_clean_with_committed_registry(self) -> None:
        registry = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        self.assertTrue(os.path.isfile(registry), "committed registry must exist")

        result = run_guard(REPO_ROOT, registry, ["--json"])

        self.assertEqual(
            result.returncode,
            0,
            "committed tree must scan clean; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )
        payload = json.loads(result.stdout)
        self.assertFalse(payload["leaked"])
        self.assertEqual(payload["matches"], [])
        self.assertGreater(payload["files_scanned"], 0)


if __name__ == "__main__":
    unittest.main()
