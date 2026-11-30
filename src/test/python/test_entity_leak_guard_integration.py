"""Integration tests: registry + audit wiring of the leak-guard gate.

Covers Acceptance Criterion 2:
  - a fixture branch with a seeded blocked token produces a blocked PR outcome
  - a clean branch produces an allowed outcome

The registry is the real blocked_hashes.json shipped in docs/factory-2.0; the
fixture branch is a temporary directory tree, never the live repository.
"""

import hashlib
import importlib.util
import json
import os
import shutil
import sys
import tempfile
import unittest

REPO_ROOT = os.path.dirname(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")
BLOCKED_HASHES_PATH = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


class RegistryAuditIntegrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()
        with open(BLOCKED_HASHES_PATH, "r", encoding="utf-8") as handle:
            cls.blocked_registry = json.load(handle)

    def setUp(self):
        self.workdir = tempfile.mkdtemp(prefix="leak-guard-fixture-")

    def tearDown(self):
        shutil.rmtree(self.workdir, ignore_errors=True)

    def _write(self, relative_path, content):
        target = os.path.join(self.workdir, relative_path)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "w", encoding="utf-8") as handle:
            handle.write(content)

    def _blocked_token_and_salt(self):
        # The shipped registry stores salted digests; pick the first entry and
        # recover its salt from the registry metadata so the fixture is real.
        salt = self.blocked_registry["salt"]
        first_digest = self.blocked_registry["hashes"][0]
        return salt, first_digest

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        salt, digest = self._blocked_token_and_salt()
        # Seed a token whose digest is the first blocked digest.
        token = self.blocked_registry["tokens"][0]
        self._write("src/leaky.txt", "prefix\nleak: %s\n" % token)
        outcome = self.guard.evaluate_branch(
            root=self.workdir, blocked_hashes=set(self.blocked_registry["hashes"]), salt=salt
        )
        self.assertEqual(outcome.status, "BLOCKED")
        self.assertTrue(outcome.findings)
        self.assertEqual(outcome.findings[0].path, "src/leaky.txt")
        self.assertEqual(outcome.findings[0].line, 2)

    def test_clean_branch_produces_allowed_outcome(self):
        salt = self.blocked_registry["salt"]
        self._write("src/clean.txt", "nothing to see here\n")
        outcome = self.guard.evaluate_branch(
            root=self.workdir, blocked_hashes=set(self.blocked_registry["hashes"]), salt=salt
        )
        self.assertEqual(outcome.status, "ALLOWED")
        self.assertEqual(outcome.findings, [])

    def test_blocked_outcome_maps_to_nonzero_exit(self):
        salt, _ = self._blocked_token_and_salt()
        token = self.blocked_registry["tokens"][0]
        self._write("src/leaky.txt", "leak: %s\n" % token)
        outcome = self.guard.evaluate_branch(
            root=self.workdir, blocked_hashes=set(self.blocked_registry["hashes"]), salt=salt
        )
        self.assertEqual(
            self.guard.exit_code_for(findings=outcome.findings, error=None), 1
        )

    def test_allowed_outcome_maps_to_zero_exit(self):
        salt = self.blocked_registry["salt"]
        self._write("src/clean.txt", "nothing to see here\n")
        outcome = self.guard.evaluate_branch(
            root=self.workdir, blocked_hashes=set(self.blocked_registry["hashes"]), salt=salt
        )
        self.assertEqual(
            self.guard.exit_code_for(findings=outcome.findings, error=None), 0
        )


if __name__ == "__main__":
    unittest.main()
