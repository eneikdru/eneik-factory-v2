"""Integration test: registry + audit gate blocked vs clean outcomes.

Simulates a fixture branch containing a seeded blocked token and asserts the
gate produces a blocked outcome; a clean branch produces an allowed outcome.
"""

from __future__ import annotations

import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

import entity_leak_guard as guard  # noqa: E402


class LeakGuardIntegrationTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.mkdtemp(prefix="leak-guard-it-")
        self.addCleanup(self._cleanup)
        self.registry = os.path.join(self.tmp, "registry.txt")
        with open(self.registry, "w", encoding="utf-8") as handle:
            handle.write("ENT-042\n")

    def _cleanup(self) -> None:
        for root, dirs, files in os.walk(self.tmp, topdown=False):
            for name in files:
                os.unlink(os.path.join(root, name))
            for name in dirs:
                os.rmdir(os.path.join(root, name))
        os.rmdir(self.tmp)

    def _branch(self, name: str, content: str) -> str:
        branch = os.path.join(self.tmp, name)
        os.makedirs(branch, exist_ok=True)
        with open(os.path.join(branch, "file.txt"), "w", encoding="utf-8") as handle:
            handle.write(content)
        return branch

    def test_seeded_blocked_token_blocks(self) -> None:
        branch = self._branch("dirty", "line one\nENT-042\n")
        code = guard.main(["--registry", self.registry, branch])
        self.assertEqual(code, guard.EXIT_LEAK)

    def test_clean_branch_allows(self) -> None:
        branch = self._branch("clean", "line one\nENT-999\n")
        code = guard.main(["--registry", self.registry, branch])
        self.assertEqual(code, guard.EXIT_CLEAN)


if __name__ == "__main__":
    unittest.main()
