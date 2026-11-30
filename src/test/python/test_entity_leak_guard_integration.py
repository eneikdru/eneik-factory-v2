"""Integration tests for the entity leak guard over fixture trees.

Covers the Acceptance Criteria:
  * a fixture branch with a seeded blocked token produces a blocked outcome
  * a clean branch produces an allowed outcome
"""

from __future__ import annotations

import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "..", "scripts"))

import entity_leak_guard as guard  # noqa: E402


SALT = "integration-salt"
BLOCKED_TOKEN = "SecretEntity"


class FixtureTree:
    def __init__(self, files: dict) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        for rel, content in files.items():
            full = os.path.join(self.root, rel)
            os.makedirs(os.path.dirname(full), exist_ok=True) if os.path.dirname(full) else None
            with open(full, "w", encoding="utf-8") as handle:
                handle.write(content)

    def __enter__(self) -> "FixtureTree":
        return self

    def __exit__(self, *exc) -> None:
        self._tmp.cleanup()


class IntegrationTest(unittest.TestCase):
    def setUp(self) -> None:
        self.blocked = (guard.salted_digest(BLOCKED_TOKEN, SALT),)

    def test_seeded_blocked_token_blocks(self) -> None:
        with FixtureTree({
            "src/main/App.java": "class App {}\n",
            "docs/notes.md": "owner is SecretEntity\n",
        }) as tree:
            result = guard.scan_path(tree.root, self.blocked, SALT)
        self.assertFalse(result.clean)
        self.assertEqual(result.exit_code(), guard.EXIT_LEAK)
        self.assertEqual(len(result.findings), 1)
        self.assertEqual(result.findings[0].path, os.path.join("docs", "notes.md"))
        self.assertEqual(result.findings[0].line_number, 1)

    def test_clean_branch_allows(self) -> None:
        with FixtureTree({
            "src/main/App.java": "class App {}\n",
            "docs/notes.md": "owner is ENT-042\n",
        }) as tree:
            result = guard.scan_path(tree.root, self.blocked, SALT)
        self.assertTrue(result.clean)
        self.assertEqual(result.exit_code(), guard.EXIT_CLEAN)

    def test_skipped_directories_are_not_scanned(self) -> None:
        with FixtureTree({
            ".git/config": "SecretEntity\n",
            "node_modules/pkg/index.js": "SecretEntity\n",
            "src/main/App.java": "class App {}\n",
        }) as tree:
            result = guard.scan_path(tree.root, self.blocked, SALT)
        self.assertTrue(result.clean)

    def test_binary_extensions_are_skipped(self) -> None:
        with FixtureTree({
            "assets/logo.png": "SecretEntity\n",
            "src/main/App.java": "class App {}\n",
        }) as tree:
            result = guard.scan_path(tree.root, self.blocked, SALT)
        self.assertTrue(result.clean)


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
