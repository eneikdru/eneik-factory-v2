"""Integration tests for the registry + audit guard gate.

Covers Acceptance Criterion 2:
  - a fixture branch with a seeded blocked token produces a blocked PR outcome
  - a clean branch produces an allowed outcome

The fixture repository is materialised in a temporary directory with a fixed
salt so the digest comparison is reproducible.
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


guard = _load_guard()

FIXED_SALT = "integration-salt-0001"


def _digest(value, salt=FIXED_SALT):
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


class GuardGateIntegrationTest(unittest.TestCase):

    def setUp(self):
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-it-")
        self.blocked_file = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(self.blocked_file, "w", encoding="utf-8") as handle:
            handle.write('{"salt": "%s", "hashes": ["%s"]}\n' % (FIXED_SALT, _digest("ENT-007")))

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _write(self, name, content):
        path = os.path.join(self.tmpdir, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("leaky.txt", "harmless\nENT-007 appears here\n")
        outcome = guard.evaluate_repository(self.tmpdir, self.blocked_file)
        self.assertEqual(outcome.status, "BLOCKED")
        self.assertTrue(outcome.leaks)

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("clean.txt", "harmless\nENT-001 appears here\n")
        outcome = guard.evaluate_repository(self.tmpdir, self.blocked_file)
        self.assertEqual(outcome.status, "ALLOWED")
        self.assertEqual(outcome.leaks, [])

    def test_blocked_outcome_does_not_echo_blocked_value(self):
        self._write("leaky.txt", "harmless\nENT-007 appears here\n")
        outcome = guard.evaluate_repository(self.tmpdir, self.blocked_file)
        rendered = outcome.render()
        self.assertNotIn("ENT-007", rendered)


if __name__ == "__main__":
    unittest.main()
