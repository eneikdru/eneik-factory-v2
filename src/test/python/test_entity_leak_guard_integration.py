"""Integration tests for the registry + audit integration of the leak guard.

Covers Acceptance Criterion 2:
  - a fixture branch with a seeded blocked token produces a blocked outcome
  - a clean branch produces an allowed outcome

The fixture trees are written to a temporary directory with fixed bytes and a
fixed salt, so the outcome is deterministic.
"""

import importlib.util
import os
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

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()
        cls.salt = "fixed-salt"
        cls.blocked_token = "ENT-042"
        cls.blocked = {cls.guard.salted_digest(cls.blocked_token, cls.salt)}

    def _write_tree(self, root, files):
        for rel_path, content in files.items():
            full = os.path.join(root, rel_path)
            os.makedirs(os.path.dirname(full), exist_ok=True)
            with open(full, "w", encoding="utf-8") as handle:
                handle.write(content)

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_tree(root, {
                "src/main/java/Example.java": "class Example {}\n",
                "src/main/java/Leak.java": "// ENT-042\n",
            })
            result = self.guard.scan_tree(root=root, salt=self.salt, blocked=self.blocked)
        self.assertEqual(result.outcome, "BLOCKED")
        self.assertEqual(result.exit_code, 1)
        self.assertEqual(len(result.findings), 1)
        self.assertEqual(result.findings[0].path, "src/main/java/Leak.java")

    def test_clean_branch_produces_allowed_outcome(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_tree(root, {
                "src/main/java/Example.java": "class Example {}\n",
                "src/main/java/Other.java": "// ENT-043\n",
            })
            result = self.guard.scan_tree(root=root, salt=self.salt, blocked=self.blocked)
        self.assertEqual(result.outcome, "ALLOWED")
        self.assertEqual(result.exit_code, 0)
        self.assertEqual(result.findings, [])

    def test_blocked_outcome_does_not_print_blocked_value(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_tree(root, {
                "src/main/java/Leak.java": "// ENT-042\n",
            })
            result = self.guard.scan_tree(root=root, salt=self.salt, blocked=self.blocked)
        rendered = self.guard.render_findings(result.findings)
        self.assertNotIn(self.blocked_token, rendered)
        self.assertIn("src/main/java/Leak.java", rendered)


if __name__ == "__main__":
    unittest.main()
