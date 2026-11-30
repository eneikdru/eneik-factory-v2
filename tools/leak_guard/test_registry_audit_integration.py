"""Integration tests: registry + audit gate over a fixture branch.

A fixture branch with a seeded blocked token must produce a BLOCKED outcome;
a clean branch must produce ALLOWED. The fixture is a real temporary git
repository so the guard runs against the same file layout an operator sees.
"""

from __future__ import annotations

import os
import subprocess
import tempfile
import unittest

from tools.leak_guard import entity_leak_guard as guard

SALT = "integration-salt"
BLOCKED_TOKEN = "VogonConstructorFleet"


def _git(repo: str, *args: str) -> None:
    subprocess.run(
        ["git", "-C", repo, *args],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class RegistryAuditIntegrationTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        _git(self.repo, "init", "-q")
        _git(self.repo, "config", "user.email", "qa@example.invalid")
        _git(self.repo, "config", "user.name", "QA")
        self.registry = os.path.join(self.repo, "registry.txt")
        _write(
            self.registry,
            f"salt={SALT}\n{guard.salted_digest(BLOCKED_TOKEN, SALT)}\n",
        )

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_seeded_blocked_token_blocks_pr(self) -> None:
        _write(os.path.join(self.repo, "src", "module.py"), "x = VogonConstructorFleet\n")
        _git(self.repo, "add", "-A")
        _git(self.repo, "commit", "-q", "-m", "seed leak")

        code, findings = guard.run(self.repo, self.registry)
        self.assertEqual(code, guard.EXIT_BLOCKED)
        self.assertTrue(any(f.path.endswith("module.py") for f in findings))

    def test_clean_branch_is_allowed(self) -> None:
        _write(os.path.join(self.repo, "src", "module.py"), "x = SafeName\n")
        _git(self.repo, "add", "-A")
        _git(self.repo, "commit", "-q", "-m", "clean")

        code, findings = guard.run(self.repo, self.registry)
        self.assertEqual(code, guard.EXIT_ALLOWED)
        self.assertEqual(findings, [])

    def test_git_directory_is_skipped(self) -> None:
        # A digest inside .git must not be treated as a leak source.
        _write(os.path.join(self.repo, ".git", "junk.txt"), "VogonConstructorFleet\n")
        code, _ = guard.run(self.repo, self.registry)
        self.assertEqual(code, guard.EXIT_ALLOWED)


if __name__ == "__main__":
    unittest.main()
