import importlib.util
import os
import tempfile
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class RegistryAndGuardIntegrationTest(unittest.TestCase):
    """Integration: registry + audit gate produce blocked vs allowed outcomes (AC2)."""

    def setUp(self):
        self.guard = _load_guard_module()
        self.salt = "fixed-integration-salt"
        self.blocked_token = "ENT-042"
        self.blocked_digest = self.guard.salted_digest(self.salt, self.blocked_token)

    def _write_branch_file(self, root, relative_path, content):
        full = os.path.join(root, relative_path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_branch_file(
                root,
                "src/main/java/com/eneik/registry/EntityRecord.java",
                "// seeded " + self.blocked_token + "\n",
            )
            result = self.guard.scan_tree(root, self.salt, [self.blocked_digest])
            self.assertEqual(result.outcome, "BLOCKED")
            self.assertTrue(result.findings)

    def test_clean_branch_produces_allowed_outcome(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_branch_file(
                root,
                "src/main/java/com/eneik/registry/EntityRecord.java",
                "// clean ENT-001\n",
            )
            result = self.guard.scan_tree(root, self.salt, [self.blocked_digest])
            self.assertEqual(result.outcome, "ALLOWED")
            self.assertEqual(result.findings, [])

    def test_blocked_outcome_maps_to_nonzero_exit(self):
        with tempfile.TemporaryDirectory() as root:
            self._write_branch_file(root, "README.md", self.blocked_token + "\n")
            result = self.guard.scan_tree(root, self.salt, [self.blocked_digest])
            self.assertNotEqual(self.guard.exit_code_for(result.findings), 0)


if __name__ == "__main__":
    unittest.main()
