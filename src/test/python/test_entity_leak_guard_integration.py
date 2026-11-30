"""Integration tests: registry + audit integration of the leak guard.

BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
blocked outcome; a clean fixture branch must produce an allowed outcome.
The fixture trees are created under a temporary directory and removed
afterwards, so no generated artifact is committed.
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


guard = _load_guard()

FIXED_SALT = "integration-fixed-salt"


class RegistryAuditIntegrationTest(unittest.TestCase):

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="leak-guard-it-")
        self.addCleanup(shutil.rmtree, self.root, True)

    def _write(self, relative_path, content):
        absolute = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(absolute), exist_ok=True)
        with open(absolute, "w", encoding="utf-8") as handle:
            handle.write(content)

    def _blocked_hashes(self):
        return {guard.salted_digest("ENT-001", FIXED_SALT)}

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("src/leaky.py", "value = 'ENT-001'\n")
        result = guard.run_guard(
            root=self.root,
            blocked_hashes=self._blocked_hashes(),
            salt=FIXED_SALT,
            token_candidates=["ENT-001"],
        )
        self.assertEqual(result.outcome, guard.ScanOutcome.LEAK)
        self.assertNotEqual(guard.exit_code_for(result.outcome), 0)

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("src/clean.py", "value = 'ENT-002'\n")
        result = guard.run_guard(
            root=self.root,
            blocked_hashes=self._blocked_hashes(),
            salt=FIXED_SALT,
            token_candidates=["ENT-001"],
        )
        self.assertEqual(result.outcome, guard.ScanOutcome.CLEAN)
        self.assertEqual(guard.exit_code_for(result.outcome), 0)

    def test_blocked_outcome_reports_offending_file_and_line(self):
        self._write("src/leaky.py", "first\nsecond\nvalue = 'ENT-001'\n")
        result = guard.run_guard(
            root=self.root,
            blocked_hashes=self._blocked_hashes(),
            salt=FIXED_SALT,
            token_candidates=["ENT-001"],
        )
        self.assertEqual(len(result.findings), 1)
        self.assertTrue(result.findings[0].path.endswith("src/leaky.py"))
        self.assertEqual(result.findings[0].line_number, 3)

    def test_blocked_outcome_never_prints_the_blocked_value(self):
        self._write("src/leaky.py", "value = 'ENT-001'\n")
        result = guard.run_guard(
            root=self.root,
            blocked_hashes=self._blocked_hashes(),
            salt=FIXED_SALT,
            token_candidates=["ENT-001"],
        )
        rendered = result.render()
        self.assertNotIn("ENT-001", rendered)
        self.assertIn("src/leaky.py", rendered)

    def test_malformed_blocked_hash_file_produces_error_outcome(self):
        self._write("src/clean.py", "value = 'ENT-002'\n")
        result = guard.run_guard(
            root=self.root,
            blocked_hashes={"not-a-hex-digest"},
            salt=FIXED_SALT,
            token_candidates=["ENT-001"],
        )
        self.assertEqual(result.outcome, guard.ScanOutcome.ERROR)
        self.assertNotEqual(guard.exit_code_for(result.outcome), 0)


if __name__ == "__main__":
    unittest.main()
