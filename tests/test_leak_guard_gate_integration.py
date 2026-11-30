"""Integration tests: registry + gate produce blocked/allowed PR outcomes."""

import os
import tempfile
import unittest

from anonymisation_registry import AnonymisationRegistry, entity_code, slot_code
from leak_guard_gate import OUTCOME_ALLOWED, OUTCOME_BLOCKED, evaluate_branch

SALT = "integration-salt-fixed"


class GateIntegrationTests(unittest.TestCase):
    def setUp(self):
        self.registry = AnonymisationRegistry(salt=SALT)
        self.registry.register(entity_code(1), slot_code(0), "blocked-token-alpha")
        self.registry.register(entity_code(2), slot_code(1), "blocked-token-beta")

    def _write(self, content):
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".txt", delete=False, encoding="utf-8"
        )
        handle.write(content)
        handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_seeded_blocked_token_blocks_pr(self):
        path = self._write("clean line\nblocked-token-alpha appears here\n")
        result = evaluate_branch([path], self.registry)
        self.assertEqual(result.outcome, OUTCOME_BLOCKED)
        self.assertTrue(result.blocked)
        self.assertEqual(result.findings[0].line_number, 2)

    def test_clean_branch_is_allowed(self):
        path = self._write("nothing sensitive\n")
        result = evaluate_branch([path], self.registry)
        self.assertEqual(result.outcome, OUTCOME_ALLOWED)
        self.assertFalse(result.blocked)

    def test_blocked_render_redacts_value(self):
        path = self._write("blocked-token-beta\n")
        result = evaluate_branch([path], self.registry)
        self.assertNotIn("blocked-token-beta", result.render())


if __name__ == "__main__":
    unittest.main()
