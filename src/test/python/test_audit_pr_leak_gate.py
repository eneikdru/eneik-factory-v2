#!/usr/bin/env python3
"""Integration test: scripts/audit_pr.py must refuse a leaking tree.

AC2: given a seeded leaking tree, the PR step is refused and the exit code is
non-zero. The test seeds the leak into a temporary copy of the repository so
no plaintext blocked name is ever committed.

If scripts/audit_pr.py does not exist yet in this branch, the test is skipped
with an explicit reason rather than silently passing - a skipped test is not a
passed test (BARCAN-TAG-06 deontic rule).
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
AUDIT_PR = os.path.join(REPO_ROOT, "scripts", "audit_pr.py")
LEAK_GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

INJECTED_TOKEN = "zzq-injected-blocked-token-91fbd29e"


def _sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@unittest.skipUnless(
    os.path.isfile(AUDIT_PR),
    "scripts/audit_pr.py is not present on this branch; leak-gate wiring is a "
    "separate slice",
)
class AuditPrLeakGateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.mkdtemp(prefix="audit-pr-test-")
        self.tree = os.path.join(self.tmpdir, "tree")
        os.makedirs(os.path.join(self.tree, "scripts"), exist_ok=True)
        os.makedirs(os.path.join(self.tree, "docs", "factory-2.0"), exist_ok=True)

        shutil.copy2(LEAK_GUARD, os.path.join(self.tree, "scripts", "entity_leak_guard.py"))
        shutil.copy2(AUDIT_PR, os.path.join(self.tree, "scripts", "audit_pr.py"))

        self.registry_path = os.path.join(
            self.tree, "docs", "factory-2.0", "blocked_hashes.json"
        )
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [_sha256_hex(INJECTED_TOKEN)]}, handle)

    def tearDown(self) -> None:
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _run_audit(self):
        return subprocess.run(
            [sys.executable, os.path.join(self.tree, "scripts", "audit_pr.py")],
            cwd=self.tree,
            capture_output=True,
            text=True,
            timeout=120,
        )

    def test_leaking_tree_is_refused(self) -> None:
        leaky = os.path.join(self.tree, "src", "leaky.py")
        os.makedirs(os.path.dirname(leaky), exist_ok=True)
        with open(leaky, "w", encoding="utf-8") as handle:
            handle.write("value = '%s'\n" % INJECTED_TOKEN)

        result = self._run_audit()

        self.assertNotEqual(result.returncode, 0, "audit_pr must refuse a leaking tree")
        combined = result.stdout + result.stderr
        self.assertNotIn(INJECTED_TOKEN, combined, "audit output must not print plaintext")

    def test_clean_tree_is_accepted(self) -> None:
        clean = os.path.join(self.tree, "src", "clean.py")
        os.makedirs(os.path.dirname(clean), exist_ok=True)
        with open(clean, "w", encoding="utf-8") as handle:
            handle.write("value = 'nothing to see here'\n")

        result = self._run_audit()

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
