"""End-to-end test of the local verification runner.

Covers Acceptance Criterion 3:
  - running the local verification runner on a repository containing a leak
    aborts before commit
  - the operator sees the offending file and line
  - the blocked value itself is never printed
"""

import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.dirname(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")
BLOCKED_HASHES_PATH = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


class LocalVerificationRunnerE2ETest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()
        with open(BLOCKED_HASHES_PATH, "r", encoding="utf-8") as handle:
            cls.blocked_registry = json.load(handle)

    def setUp(self):
        self.workdir = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        subprocess.run(["git", "init", "-q"], cwd=self.workdir, check=True)
        subprocess.run(
            ["git", "config", "user.email", "qa@example.invalid"],
            cwd=self.workdir,
            check=True,
        )
        subprocess.run(
            ["git", "config", "user.name", "QA"], cwd=self.workdir, check=True
        )

    def tearDown(self):
        shutil.rmtree(self.workdir, ignore_errors=True)

    def _write(self, relative_path, content):
        target = os.path.join(self.workdir, relative_path)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "w", encoding="utf-8") as handle:
            handle.write(content)

    def test_leak_aborts_before_commit_and_reports_location_without_value(self):
        token = self.blocked_registry["tokens"][0]
        self._write("src/leaky.txt", "first line\nleak: %s\n" % token)
        subprocess.run(["git", "add", "-A"], cwd=self.workdir, check=True)

        result = self.guard.run_local_verification(
            root=self.workdir,
            blocked_hashes=set(self.blocked_registry["hashes"]),
            salt=self.blocked_registry["salt"],
        )

        # The run aborts before commit.
        self.assertFalse(result.committed)
        self.assertEqual(result.exit_code, 1)

        # The operator sees the offending file and line.
        self.assertIn("src/leaky.txt", result.output)
        self.assertIn("2", result.output)

        # The blocked value itself is never printed.
        self.assertNotIn(token, result.output)

        # No commit was created.
        log = subprocess.run(
            ["git", "log", "--oneline"],
            cwd=self.workdir,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(log.stdout.strip(), "")

    def test_clean_repository_commits_successfully(self):
        self._write("src/clean.txt", "nothing to see here\n")
        subprocess.run(["git", "add", "-A"], cwd=self.workdir, check=True)

        result = self.guard.run_local_verification(
            root=self.workdir,
            blocked_hashes=set(self.blocked_registry["hashes"]),
            salt=self.blocked_registry["salt"],
        )

        self.assertTrue(result.committed)
        self.assertEqual(result.exit_code, 0)


if __name__ == "__main__":
    unittest.main()
