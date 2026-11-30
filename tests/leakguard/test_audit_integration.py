"""Integration tests for the registry + audit seam.

A fixture branch with a seeded blocked token must produce a blocked PR outcome;
a clean branch must produce an allowed one.
"""

from __future__ import annotations

import unittest

from tools.leakguard.audit import AuditOutcome, evaluate_branch
from tools.leakguard.guard import LeakGuard
from tools.leakguard.registry import AnonymisationRegistry

SALT = "fixed-test-salt"
BLOCKED = "RealPersonName"


def _registry() -> AnonymisationRegistry:
    probe = LeakGuard(salt=SALT, digests=[])
    return AnonymisationRegistry.from_pairs(
        [("ENT-001", "SLOT-00", probe.digest(BLOCKED))]
    )


def _guard(registry: AnonymisationRegistry) -> LeakGuard:
    return LeakGuard(salt=SALT, digests=registry.digests)


class AuditIntegrationTests(unittest.TestCase):
    def test_seeded_blocked_branch_is_blocked(self) -> None:
        registry = _registry()
        verdict = evaluate_branch(
            _guard(registry),
            [("src/app.py", ["ok", f"name = '{BLOCKED}'"]), ("src/other.py", ["ok"])],
            registry.malformed,
        )
        self.assertIs(verdict.outcome, AuditOutcome.BLOCKED)
        self.assertFalse(verdict.pr_allowed)
        self.assertEqual(verdict.offending, [("src/app.py", 2)])

    def test_clean_branch_is_allowed(self) -> None:
        registry = _registry()
        verdict = evaluate_branch(
            _guard(registry),
            [("src/app.py", ["ENT-001 SLOT-00"]), ("src/other.py", ["ok"])],
            registry.malformed,
        )
        self.assertIs(verdict.outcome, AuditOutcome.ALLOWED)
        self.assertTrue(verdict.pr_allowed)
        self.assertEqual(verdict.offending, [])

    def test_malformed_registry_never_allowed(self) -> None:
        registry = AnonymisationRegistry.parse(["garbage"])
        verdict = evaluate_branch(_guard(registry), [("src/app.py", ["ok"])], registry.malformed)
        self.assertIs(verdict.outcome, AuditOutcome.MALFORMED)
        self.assertFalse(verdict.pr_allowed)

    def test_offending_entries_never_contain_blocked_value(self) -> None:
        registry = _registry()
        verdict = evaluate_branch(
            _guard(registry), [("src/app.py", [BLOCKED])], registry.malformed
        )
        self.assertNotIn(BLOCKED, repr(verdict.offending))


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
