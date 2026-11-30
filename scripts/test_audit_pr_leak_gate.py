#!/usr/bin/env python3
"""Integration test: audit_pr.py must refuse the PR step on a leaking tree.

Drives the real audit script as a subprocess against a seeded leaking tree and
asserts a non-zero exit code plus a refusal message. The seeded token is a
fixed synthetic string; its digest is computed at test time so no plaintext
blocked name is committed.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
AUDIT = os.path.join(HERE, "audit_pr.py")

sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402

INJECTED_TOKEN = "zzq-synthetic-leak-token-0042"


@unittest.skipUnless(os.path.isfile(AUDIT), "scripts/audit_pr.py not present")
class AuditPrLeakGateTest(unittest.TestCase):

    def _seed(self, tmp: str, leaking: bool) -> str:
        registry = os.path.join(tmp, "blocked_hashes.json")
        with open(registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [guard.sha256_hex(INJECTED_TOKEN)]}, handle)

        tree = os.path.join(tmp, "tree")
        os.makedirs(tree, exist_ok=True)
        target = os.path.join(tree, "module.py")
        with open(target, "w", encoding="utf-8") as handle:
            if leaking:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)
            else:
                handle.write("value = 'clean'\n")
        return registry

    def test_audit_refuses_pr_step_on_leaking_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._seed(tmp, leaking=True)
            completed = subprocess.run(
                [
                    sys.executable,
                    AUDIT,
                    "--root",
                    os.path.join(tmp, "tree"),
                    "--registry",
                    registry,
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(completed.returncode, 0, completed.stdout)
            combined = (completed.stdout + completed.stderr).lower()
            self.assertTrue(
                "refus" in combined or "leak" in combined or "block" in combined,
                combined,
            )
            self.assertNotIn(INJECTED_TOKEN, completed.stdout)

    def test_audit_allows_clean_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._seed(tmp, leaking=False)
            completed = subprocess.run(
                [
                    sys.executable,
                    AUDIT,
                    "--root",
                    os.path.join(tmp, "tree"),
                    "--registry",
                    registry,
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(completed.returncode, 0, completed.stdout + completed.stderr)


if __name__ == "__main__":
    unittest.main()
