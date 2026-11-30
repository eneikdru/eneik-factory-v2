#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def _write_registry(directory: Path, tokens) -> Path:
    registry = directory / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [guard.sha256_hex(t) for t in tokens]}),
        encoding="utf-8",
    )
    return registry


class EntityLeakGuardTest(unittest.TestCase):
    def test_injected_blocked_token_exits_non_zero_and_reports_hash_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            registry = _write_registry(root, ["BlockedEntityName"])
            artefact = root / "artefact.txt"
            artefact.write_text("clean line\nleaked BlockedEntityName here\n", encoding="utf-8")

            result = subprocess.run(
                [sys.executable, str(GUARD), "--registry", str(registry), str(artefact)],
                capture_output=True,
                text=True,
            )

            self.assertEqual(result.returncode, 1, result.stderr)
            self.assertIn("artefact.txt:2", result.stdout)
            self.assertIn("sha256:", result.stdout)
            self.assertNotIn("BlockedEntityName", result.stdout)
            self.assertNotIn("BlockedEntityName", result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            registry = _write_registry(root, ["BlockedEntityName"])
            artefact = root / "clean.txt"
            artefact.write_text("nothing to see\n", encoding="utf-8")

            result = subprocess.run(
                [sys.executable, str(GUARD), "--registry", str(registry), str(artefact)],
                capture_output=True,
                text=True,
            )

            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("compared 1 hash(es)", result.stdout)
            self.assertIn("1 file(s)", result.stdout)

    def test_guard_source_contains_no_plaintext_blocked_name(self):
        source = GUARD.read_text(encoding="utf-8")
        self.assertNotIn("BlockedEntityName", source)

    def test_registry_rejects_plaintext_entries(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = Path(tmp) / "bad.json"
            registry.write_text(json.dumps({"blocked_hashes": ["not-a-hash"]}), encoding="utf-8")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry)

    def test_single_implementation_covers_multiple_surfaces(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            registry = _write_registry(root, ["BlockedEntityName"])
            for surface in ("code", "prompts", "logs", "context-bundles"):
                directory = root / surface
                directory.mkdir()
                (directory / "a.txt").write_text("BlockedEntityName\n", encoding="utf-8")

            result = subprocess.run(
                [
                    sys.executable,
                    str(GUARD),
                    "--registry",
                    str(registry),
                    str(root / "code"),
                    str(root / "prompts"),
                    str(root / "logs"),
                    str(root / "context-bundles"),
                ],
                capture_output=True,
                text=True,
            )

            self.assertEqual(result.returncode, 1, result.stderr)
            for surface in ("code", "prompts", "logs", "context-bundles"):
                self.assertIn(surface, result.stdout)


if __name__ == "__main__":
    unittest.main()
