"""Integration tests for the registry and audit integration.

A fixture branch with a seeded blocked token produces a blocked PR outcome;
a clean branch produces an allowed one.
"""

import os
import tempfile
import unittest

from tools.leak_guard.guard import GuardConfig, digest_token
from tools.leak_guard.registry import AnonymisationRegistry, audit_guard_result

SALT = "integration-salt"
BLOCKED_VALUE = "Globex Industries"
ENTITY_ID = "ENT-042"


class RegistryIntegrationTests(unittest.TestCase):
    def setUp(self):
        self.config = GuardConfig(salt=SALT)
        self.registry = AnonymisationRegistry(self.config)
        self.registry.register(ENTITY_ID, BLOCKED_VALUE)

    def test_seeded_blocked_token_blocks_pr(self):
        guard = self.registry.build_guard()
        result = guard.scan_text("src/config.py", "partner = '{0}'".format(BLOCKED_VALUE))
        outcome = audit_guard_result(result)
        self.assertFalse(outcome.allowed)
        self.assertEqual(len(outcome.findings), 1)
        self.assertEqual(outcome.findings[0].entity_id, ENTITY_ID)

    def test_clean_branch_allows_pr(self):
        guard = self.registry.build_guard()
        result = guard.scan_text("src/config.py", "partner = 'ENT-042'")
        outcome = audit_guard_result(result)
        self.assertTrue(outcome.allowed)
        self.assertEqual(outcome.findings, [])

    def test_registry_never_stores_plaintext(self):
        for entry in self.registry.entries():
            self.assertNotIn(BLOCKED_VALUE, entry.digest)

    def test_registry_loads_from_lines(self):
        digest = digest_token(BLOCKED_VALUE, SALT)
        fresh = AnonymisationRegistry(self.config)
        findings = fresh.load_from_lines(["{0}\t{1}".format(ENTITY_ID, digest)])
        self.assertEqual(findings, [])
        self.assertEqual(len(fresh.entries()), 1)


if __name__ == "__main__":
    unittest.main()
