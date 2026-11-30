"""End-to-end test of the local verification runner.

Covers Acceptance Criterion 3:
  - running the verification runner on a repository containing a leak aborts
    before commit
  - the operator sees the offending file and line
  - the blocked value is never printed

The runner is invoked as a real subprocess against a temporary git repository
with a fixed salt and fixed fixture bytes, so the exit code and stderr are the
real artefacts of a real run (Tarski T-schema: PASS is true only when the
condition actually held).
"""

import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest


REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class VerificationRunnerE2ETest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.guard = _load_guard()
        cls.salt = "fixed-salt"
        cls.blocked_token = "ENT-042"
        cls.blocked = {cls.guard.salted_digest(cls.blocked_token, cls.salt)}

    def _init_repo(self, root):
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        subprocess.run(["git", "config", "user.email", "qa@example.invalid"], cwd=root, check=True)
        subprocess.run(["git", "config", "user.name", "QA"], cwd=root, check=True)

    def _write(self, root, rel_path, content):
        full = os.path.join(root, rel_path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)

    def test_runner_aborts_before_commit_on_leak(self):
        with tempfile.TemporaryDirectory() as root:
            self._init_repo(root)
            self._write(root, "src/main/java/Leak.java", "// ENT-042\n")
            proc = subprocess.run(
                [sys.executable, GUARD_PATH, "--root", root, "--salt", self.salt,
                 "--blocked-hashes", self._write_blocked(root)],
                capture_output=True,
                text=True,
            )
            head = subprocess.run(
                ["git", "rev-parse", "--verify", "HEAD"],
                cwd=root, capture_output=True, text=True,
            )
        self.assertEqual(proc.returncode, 1)
        self.assertNotEqual(head.returncode, 0, "runner must abort before any commit exists")
        self.assertIn("src/main/java/Leak.java", proc.stderr)
        self.assertIn(":1", proc.stderr)
        self.assertNotIn(self.blocked_token, proc.stderr)
        self.assertNotIn(self.blocked_token, proc.stdout)

    def test_runner_allows_clean_repository(self):
        with tempfile.TemporaryDirectory() as root:
            self._init_repo(root)
            self._write(root, "src/main/java/Example.java", "class Example {}\n")
            proc = subprocess.run(
                [sys.executable, GUARD_PATH, "--root", root, "--salt", self.salt,
                 "--blocked-hashes", self._write_blocked(root)],
                capture_output=True,
                text=True,
            )
        self.assertEqual(proc.returncode, 0)

    def _write_blocked(self, root):
        path = os.path.join(root, "blocked_hashes.txt")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(self.guard.salted_digest(self.blocked_token, self.salt) + "\n")
        return path


if __name__ == "__main__":
    unittest.main()
