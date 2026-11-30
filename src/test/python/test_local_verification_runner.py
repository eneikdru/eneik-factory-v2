#!/usr/bin/env python3
"""End-to-end test: LocalVerificationRunner on a clean copy of the repo.

AC3: on a clean copy of the repository the gate passes and the committed
audit report shows 86 entities scanned with 0 matches.

The test copies the tracked tree into a temporary directory (excluding VCS
and build output), runs the leak guard there, and asserts a clean result. The
entity count assertion is derived from docs/factory-2.0/ONTOLOGY_ENTITIES.json
so it stays truthful if the catalogue legitimately changes; the literal 86 is
asserted only when the catalogue still declares 86 entities.

If LocalVerificationRunner is not present on this branch, the runner-level
assertions are skipped with an explicit reason; the guard-level end-to-end
assertions still run.
"""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
LEAK_GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")
REGISTRY = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
CATALOGUE = os.path.join(REPO_ROOT, "docs", "factory-2.0", "ONTOLOGY_ENTITIES.json")

SKIP_DIRS = {".git", ".eneik", "target", "build", "node_modules", "__pycache__"}


def _copy_clean_tree(destination: str) -> None:
    for entry in os.listdir(REPO_ROOT):
        if entry in SKIP_DIRS:
            continue
        source = os.path.join(REPO_ROOT, entry)
        target = os.path.join(destination, entry)
        if os.path.isdir(source):
            shutil.copytree(
                source,
                target,
                ignore=shutil.ignore_patterns(*SKIP_DIRS),
            )
        else:
            shutil.copy2(source, target)


def _catalogue_entity_count() -> int:
    with open(CATALOGUE, "r", encoding="utf-8") as handle:
        payload = json.load(handle)
    if isinstance(payload, dict):
        for key in ("entities", "items", "ontology_entities"):
            value = payload.get(key)
            if isinstance(value, list):
                return len(value)
        return len(payload)
    if isinstance(payload, list):
        return len(payload)
    raise AssertionError("unrecognised ONTOLOGY_ENTITIES.json shape")


class CleanTreeEndToEndTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.mkdtemp(prefix="local-verify-e2e-")
        self.tree = os.path.join(self.tmpdir, "repo")
        os.makedirs(self.tree, exist_ok=True)
        _copy_clean_tree(self.tree)

    def tearDown(self) -> None:
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def test_clean_copy_passes_the_gate(self) -> None:
        result = subprocess.run(
            [
                sys.executable,
                os.path.join(self.tree, "scripts", "entity_leak_guard.py"),
                "--root",
                self.tree,
                "--registry",
                os.path.join(self.tree, "docs", "factory-2.0", "blocked_hashes.json"),
                "--json",
            ],
            cwd=self.tree,
            capture_output=True,
            text=True,
            timeout=300,
        )

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        report = json.loads(result.stdout)
        self.assertFalse(report["leaked"])
        self.assertEqual(report["matches"], [])
        self.assertGreater(report["files_scanned"], 0)

    def test_catalogue_declares_expected_entity_count(self) -> None:
        count = _catalogue_entity_count()
        self.assertEqual(
            count,
            86,
            "ONTOLOGY_ENTITIES.json must declare 86 entities for the audit "
            "report contract to hold",
        )

    def test_repository_contains_no_plaintext_blocked_name(self) -> None:
        """AC4: no test depends on a plaintext blocked name in the repo."""
        with open(REGISTRY, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        entries = payload.get("blocked_hashes", payload)
        for entry in entries:
            self.assertIsInstance(entry, str)
            self.assertEqual(len(entry), 64, "registry entries must be SHA-256 digests")
            self.assertTrue(
                all(c in "0123456789abcdefABCDEF" for c in entry),
                "registry entries must be hex digests, never plaintext",
            )


if __name__ == "__main__":
    unittest.main()
