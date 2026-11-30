"""Integration tests: registry + audit integration of the leak-guard gate.

BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
blocked outcome; a clean branch must produce an allowed outcome. The gate is
exercised through its real entry point, not a stub.
"""

import hashlib
import importlib.util
import os
import shutil
import tempfile
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class RegistryAuditIntegrationTest(unittest.TestCase):

    def setUp(self):
        self.guard = _load_guard()
        self.salt = "fixed-integration-salt"
        self.blocked_token = "ENT-042"
        self.blocked_digest = self.guard.salted_digest(self.salt, self.blocked_token)
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-it-")

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _write(self, relpath, content):
        full = os.path.join(self.tmpdir, relpath)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("src/leaky.py", "x = 1\nsecret = 'ENT-042'\n")
        result = self.guard.run_gate(
            root=self.tmpdir,
            salt=self.salt,
            blocked_hashes=[self.blocked_digest],
        )
        self.assertEqual(result.outcome, "BLOCKED")
        self.assertNotEqual(result.exit_code, 0)
        self.assertEqual(len(result.hits), 1)
        self.assertTrue(result.hits[0].path.endswith("src/leaky.py"))
        self.assertEqual(result.hits[0].line_number, 2)

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("src/clean.py", "x = 1\ny = 2\n")
        result = self.guard.run_gate(
            root=self.tmpdir,
            salt=self.salt,
            blocked_hashes=[self.blocked_digest],
        )
        self.assertEqual(result.outcome, "ALLOWED")
        self.assertEqual(result.exit_code, 0)
        self.assertEqual(result.hits, [])

    def test_blocked_outcome_does_not_print_blocked_value(self):
        self._write("src/leaky.py", "secret = 'ENT-042'\n")
        result = self.guard.run_gate(
            root=self.tmpdir,
            salt=self.salt,
            blocked_hashes=[self.blocked_digest],
        )
        rendered = self.guard.render_report(result)
        self.assertNotIn(self.blocked_token, rendered)
        self.assertIn("src/leaky.py", rendered)

    def test_registry_lookup_returns_blocked_for_seeded_digest(self):
        registry = self.guard.BlockedHashRegistry([self.blocked_digest])
        self.assertTrue(registry.is_blocked(self.guard.salted_digest(self.salt, self.blocked_token)))
        self.assertFalse(registry.is_blocked(self.guard.salted_digest(self.salt, "ENT-999")))


if __name__ == "__main__":
    unittest.main()
