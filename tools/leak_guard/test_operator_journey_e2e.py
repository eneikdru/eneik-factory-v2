"""End-to-end operator journey for the local verification runner.

Given a repository containing a leak, when the operator runs the local
verification runner, then the run aborts before commit and the operator sees
the offending file and line without the blocked value being printed.
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest

from tools.leak_guard import entity_leak_guard as guard

SALT = "e2e-salt"
BLOCKED_TOKEN = "Slartibartfast"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class OperatorJourneyE2ETest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        self.registry = os.path.join(self.repo, "registry.txt")
        _write(
            self.registry,
            f"salt={SALT}\n{guard.salted_digest(BLOCKED_TOKEN, SALT)}\n",
        )

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _run_cli(self) -> subprocess.CompletedProcess:
        return subprocess.run(
            [
                sys.executable,
                "-m",
                "tools.leak_guard.entity_leak_guard",
                "--root",
                self.repo,
                "--registry",
                self.registry,
            ],
            capture_output=True,
            text=True,
            cwd=os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))),
        )

    def test_leak_aborts_before_commit_and_reports_location(self) -> None:
        _write(os.path.join(self.repo, "src", "leaky.py"), "a = 1\nb = Slartibartfast\n")

        result = self._run_cli()

        self.assertEqual(result.returncode, guard.EXIT_BLOCKED)
        self.assertIn("leaky.py:2", result.stderr)
        self.assertNotIn(BLOCKED_TOKEN, result.stderr)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_clean_repo_passes(self) -> None:
        _write(os.path.join(self.repo, "src", "clean.py"), "a = 1\n")

        result = self._run_cli()

        self.assertEqual(result.returncode, guard.EXIT_ALLOWED)
        self.assertIn("clean", result.stdout)


if __name__ == "__main__":
    unittest.main()
