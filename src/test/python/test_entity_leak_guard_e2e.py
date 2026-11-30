"""End-to-end operator journey for the local verification runner.

Role: BARCAN-TAG-06 (QA Automation).

Given a repository containing a leak, when the local verification runner is
executed, then the run aborts before commit and the operator sees the
offending file and line without the blocked value being printed.
"""

import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest


_HERE = os.path.dirname(os.path.abspath(__file__))
_REPO_ROOT = os.path.abspath(os.path.join(_HERE, "..", "..", ".."))
_GUARD_PATH = os.path.join(_REPO_ROOT, "scripts", "entity_leak_guard.py")

SALT = "e2e-salt"
BLOCKED_TOKEN = "ENT-042"


def _digest(token):
    return hashlib.sha256((SALT + token).encode("utf-8")).hexdigest()


def _git(repo, *args):
    return subprocess.run(
        ["git", "-C", repo, *args],
        check=True,
        capture_output=True,
        text=True,
    )


class LocalVerificationRunnerE2ETest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        self.repo = os.path.join(self.tmp, "repo")
        os.makedirs(self.repo)
        _git(self.repo, "init", "-q")
        _git(self.repo, "config", "user.email", "qa@example.invalid")
        _git(self.repo, "config", "user.name", "QA")
        _git(self.repo, "checkout", "-q", "-b", "main")

        self.blocked_file = os.path.join(self.tmp, "blocked_hashes.json")
        with open(self.blocked_file, "w", encoding="utf-8") as fh:
            json.dump({"salt": SALT, "hashes": [_digest(BLOCKED_TOKEN)]}, fh)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _head(self):
        return _git(self.repo, "rev-parse", "HEAD").stdout.strip()

    def test_leak_aborts_before_commit_and_redacts_value(self):
        with open(os.path.join(self.repo, "README.md"), "w", encoding="utf-8") as fh:
            fh.write("# fixture\n")
        _git(self.repo, "add", "README.md")
        _git(self.repo, "commit", "-q", "-m", "baseline")
        baseline = self._head()

        leak_path = os.path.join(self.repo, "src", "Leak.java")
        os.makedirs(os.path.dirname(leak_path), exist_ok=True)
        with open(leak_path, "w", encoding="utf-8") as fh:
            fh.write("class Leak {\n  String x = \"%s\";\n}\n" % BLOCKED_TOKEN)
        _git(self.repo, "add", "src/Leak.java")

        result = subprocess.run(
            [
                sys.executable,
                _GUARD_PATH,
                "--root",
                self.repo,
                "--blocked-hashes",
                self.blocked_file,
            ],
            capture_output=True,
            text=True,
        )

        self.assertEqual(result.returncode, 1, msg=result.stdout + result.stderr)
        self.assertIn("src/Leak.java", result.stdout)
        self.assertIn(":2", result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stderr)
        self.assertEqual(self._head(), baseline)


if __name__ == "__main__":
    unittest.main()
