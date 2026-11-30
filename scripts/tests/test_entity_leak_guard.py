#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard fails (non-zero exit) and that its report names only the hash
prefix and file path -- never the plaintext token. A clean tree must pass with
zero matches.

No plaintext blocked name is committed to the repository: the registry fixture
is generated at test time from a synthetic token via SHA-256.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"

# Synthetic token used only inside the test process. It is never written to a
# committed file; the registry fixture holds only its SHA-256 digest.
SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticLeakToken9X"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: Path, registry: Path, extra_args=None):
    args = [sys.executable, str(GUARD), "--root", str(root), "--registry", str(registry)]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(args, capture_output=True, text=True, check=False)


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must, not only that it passes when clean."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.registry = self.tmp / "blocked_hashes.json"
        self.registry.write_text(
            json.dumps({"blocked_hashes": [sha256_hex(SYNTHETIC_BLOCKED_TOKEN)]}),
            encoding="utf-8",
        )
        self.tree = self.tmp / "tree"
        self.tree.mkdir()

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_injected_blocked_token_causes_non_zero_exit(self) -> None:
        leak_file = self.tree / "leak.py"
        leak_file.write_text(
            "# harmless comment\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
            encoding="utf-8",
        )

        result = run_guard(self.tree, self.registry)

        self.assertNotEqual(result.returncode, 0, "guard must fail on an injected leak")
        self.assertEqual(result.returncode, 1, "leak must map to exit code 1")

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        leak_file = self.tree / "leak.py"
        leak_file.write_text(
            "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
            encoding="utf-8",
        )

        result = run_guard(self.tree, self.registry, extra_args=["--json"])

        self.assertEqual(result.returncode, 1)
        report = json.loads(result.stdout)
        self.assertTrue(report["leaked"])
        self.assertGreaterEqual(len(report["matches"]), 1)
        match = report["matches"][0]
        self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
        self.assertTrue(match["path"].endswith("leak.py"))
        self.assertEqual(match["hash_prefix"], sha256_hex(SYNTHETIC_BLOCKED_TOKEN)[:12])
        # The plaintext token must never appear in the report.
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, result.stderr)

    def test_clean_tree_passes_with_zero_matches(self) -> None:
        (self.tree / "clean.py").write_text("value = 'nothing-to-see'\n", encoding="utf-8")

        result = run_guard(self.tree, self.registry, extra_args=["--json"])

        self.assertEqual(result.returncode, 0, "clean tree must pass the gate")
        report = json.loads(result.stdout)
        self.assertFalse(report["leaked"])
        self.assertEqual(report["matches"], [])
        self.assertEqual(report["registry_size"], 1)

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = self.tmp / "bad_registry.json"
        bad_registry.write_text(
            json.dumps({"blocked_hashes": ["not-a-hash-plaintext-name"]}),
            encoding="utf-8",
        )
        (self.tree / "clean.py").write_text("value = 1\n", encoding="utf-8")

        result = run_guard(self.tree, bad_registry)

        self.assertEqual(result.returncode, 2, "malformed registry must map to exit code 2")

    def test_missing_registry_is_a_config_error(self) -> None:
        missing = self.tmp / "does-not-exist.json"
        (self.tree / "clean.py").write_text("value = 1\n", encoding="utf-8")

        result = run_guard(self.tree, missing)

        self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
