"""Integration tests: registry + audit integration for the leak guard.

BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
blocked outcome; a clean branch must produce an allowed outcome.
"""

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
        self.tmp = tempfile.mkdtemp(prefix="leak-guard-it-")
        self.salt = "integration-salt"
        self.token = "ENT-042"
        self.blocked = [self.guard.salted_digest(self.token, self.salt)]

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _write(self, name, content):
        path = os.path.join(self.tmp, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("leaky.txt", "clean line\nseeded ENT-042 leak\n")
        outcome = self.guard.run_guard(self.tmp, self.blocked, self.salt)
        self.assertEqual(outcome.status, "BLOCKED")
        self.assertTrue(outcome.leaks)
        self.assertEqual(outcome.leaks[0][0], "leaky.txt")

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("clean.txt", "nothing to see here\n")
        outcome = self.guard.run_guard(self.tmp, self.blocked, self.salt)
        self.assertEqual(outcome.status, "ALLOWED")
        self.assertEqual(outcome.leaks, [])

    def test_blocked_outcome_does_not_print_blocked_value(self):
        self._write("leaky.txt", "seeded ENT-042 leak\n")
        outcome = self.guard.run_guard(self.tmp, self.blocked, self.salt)
        rendered = self.guard.render_outcome(outcome)
        self.assertNotIn(self.token, rendered)
        self.assertIn("leaky.txt", rendered)

    def test_malformed_blocked_hash_file_blocks_run(self):
        bad = os.path.join(self.tmp, "blocked_hashes.json")
        with open(bad, "w", encoding="utf-8") as handle:
            handle.write("not-json")
        with self.assertRaises(self.guard.MalformedHashLineError):
            self.guard.load_blocked_hashes(bad)


if __name__ == "__main__":
    unittest.main()
