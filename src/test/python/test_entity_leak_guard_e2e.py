"""End-to-end test of the local verification runner.

Covers Acceptance Criterion 3:
  - running the local verification runner on a repository containing a leak
    aborts before commit
  - the operator sees the offending file and line
  - the blocked value is NOT printed
"""

import importlib.util
import os
import subprocess
import tempfile
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(__file__)))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class LocalRunnerE2ETest(unittest.TestCase):

    SALT = "fixed-e2e-salt-0001"
    BLOCKED = "ENT-042"

    def setUp(self):
        self.guard = _load_guard()
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        self._git("init", "-q")
        self._git("config", "user.email", "qa@example.invalid")
        self._git("config", "user.name", "QA")
        self.blocked_digest = self.guard.salted_digest(self.BLOCKED, self.SALT)

    def tearDown(self):
        self.tmp.cleanup()

    def _git(self, *args):
        subprocess.run(
            ["git", *args], cwd=self.repo, check=True,
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )

    def _write(self, rel, content):
        path = os.path.join(self.repo, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(content)

    def test_leak_aborts_before_commit_and_redacts_value(self):
        self._write("src/Leak.java", "line one\nString x = \"" + self.BLOCKED + "\";\n")
        self._git("add", ".")

        outcome = self.guard.run_local_verification(
            root=self.repo,
            blocked_digests={self.blocked_digest},
            salt=self.SALT,
        )

        # Aborted before commit.
        self.assertTrue(outcome.aborted)
        self.assertNotEqual(outcome.exit_code, 0)

        # Operator sees offending file and line.
        self.assertIn("src/Leak.java", outcome.report)
        self.assertIn(":2", outcome.report)

        # Blocked value is never printed.
        self.assertNotIn(self.BLOCKED, outcome.report)

        # Nothing was committed.
        log = subprocess.run(
            ["git", "log", "--oneline"], cwd=self.repo,
            capture_output=True, text=True, check=True,
        )
        self.assertEqual(log.stdout.strip(), "")

    def test_clean_repo_commits(self):
        self._write("src/Clean.java", "public class Clean { }\n")
        self._git("add", ".")
        outcome = self.guard.run_local_verification(
            root=self.repo,
            blocked_digests={self.blocked_digest},
            salt=self.SALT,
        )
        self.assertFalse(outcome.aborted)
        self.assertEqual(outcome.exit_code, 0)


if __name__ == "__main__":
    unittest.main()
