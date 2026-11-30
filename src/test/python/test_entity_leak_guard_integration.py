"""Integration tests: registry + audit on a fixture branch.

A fixture branch with a seeded blocked token must produce a blocked outcome;
a clean branch must produce an allowed one.
"""

import os
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "..", "scripts"))

import entity_leak_guard as guard  # noqa: E402


class FixtureBranchTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="leak-fixture-")
        self.addCleanup(shutil.rmtree, self.root, True)
        self.blocked = "blocked-entity-token"
        self.digest = guard.salted_digest(self.blocked)

    def _write(self, name, content):
        path = os.path.join(self.root, name)
        os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("src/leaky.py", "x = 1\nname = '%s'\n" % self.blocked)
        findings = guard.scan_paths(self.root, {self.digest})
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].line, 2)
        self.assertEqual(guard.exit_code_for(findings), guard.EXIT_LEAK)

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("src/clean.py", "x = 1\nname = 'ENT-001'\n")
        findings = guard.scan_paths(self.root, {self.digest})
        self.assertEqual(findings, [])
        self.assertEqual(guard.exit_code_for(findings), guard.EXIT_CLEAN)

    def test_skips_vendored_directories(self):
        self._write("node_modules/pkg/leak.py", "name = '%s'\n" % self.blocked)
        findings = guard.scan_paths(self.root, {self.digest})
        self.assertEqual(findings, [])


if __name__ == "__main__":
    unittest.main()
