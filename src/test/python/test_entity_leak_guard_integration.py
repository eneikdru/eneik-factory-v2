"""Integration tests for the registry + audit gate composition (BARCAN-TAG-06).

A fixture branch with a seeded blocked token must produce a blocked outcome;
a clean branch must produce an allowed one. The gate is modelled as the
composition of registry loading and a scan over the branch tree, which is
exactly what the CI gate does.
"""

from __future__ import annotations

import importlib.util
import json
import os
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


class GateOutcome:
    """Minimal model of the audit gate outcome."""

    def __init__(self, allowed: bool, report):
        self.allowed = allowed
        self.report = report


def run_gate(root: str, registry_path: str) -> GateOutcome:
    blocked = guard.load_blocked_hashes(registry_path)
    report = guard.scan(root, blocked)
    return GateOutcome(allowed=not report.leaked, report=report)


class GateIntegrationTests(unittest.TestCase):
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

    def test_seeded_blocked_token_blocks_branch(self):
        seeded = "ENT-007"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "src").mkdir()
            Path(root, "src", "module.py").write_text(
                "# seeded leak\nname = '%s'\n" % seeded, encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex(seeded)])
            outcome = run_gate(root, registry)
            self.assertFalse(outcome.allowed)
            self.assertTrue(outcome.report.leaked)
            self.assertEqual(len(outcome.report.matches), 1)
            self.assertTrue(outcome.report.matches[0].path.endswith("module.py"))

    def test_clean_branch_is_allowed(self):
        with tempfile.TemporaryDirectory() as root:
            Path(root, "src").mkdir()
            Path(root, "src", "module.py").write_text(
                "# clean\nname = 'ENT-001'\n", encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex("ENT-007")])
            outcome = run_gate(root, registry)
            self.assertTrue(outcome.allowed)
            self.assertFalse(outcome.report.leaked)

    def test_multiple_surfaces_are_all_scanned(self):
        seeded = "ENT-007"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "a.py").write_text("x = 1\n", encoding="utf-8")
            Path(root, "b.md").write_text(
                "leak %s\n" % seeded, encoding="utf-8"
            )
            Path(root, "c.json").write_text(
                json.dumps({"k": seeded}), encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex(seeded)])
            outcome = run_gate(root, registry)
            self.assertFalse(outcome.allowed)
            self.assertEqual(len(outcome.report.matches), 2)

    def test_skipped_directories_are_not_scanned(self):
        seeded = "ENT-007"
        with tempfile.TemporaryDirectory() as root:
            Path(root, ".eneik").mkdir()
            Path(root, ".eneik", "record.py").write_text(
                "x = '%s'\n" % seeded, encoding="utf-8"
            )
            registry = self._registry([guard.sha256_hex(seeded)])
            outcome = run_gate(root, registry)
            self.assertTrue(outcome.allowed)


if __name__ == "__main__":
    unittest.main()
