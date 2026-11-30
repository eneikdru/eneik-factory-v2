"""Integration tests: registry + audit gate outcome on a real fixture branch.

Role: BARCAN-TAG-06 (QA Automation).

Each test builds a throwaway git repository, seeds a blocked token into a
file, and runs the guard as a subprocess against the real
scripts/entity_leak_guard.py entry point. This proves the gate outcome
(blocked vs allowed) end-to-end rather than asserting it from a mock.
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

SALT = "integration-test-salt"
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


class RegistryAuditGateIntegrationTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="leak-guard-it-")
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

    def _run_guard(self):
        return subprocess.run(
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

    def test_clean_branch_is_allowed(self):
        with open(os.path.join(self.repo, "Clean.java"), "w", encoding="utf-8") as fh:
            fh.write("class Clean {}\n")
        _git(self.repo, "add", "Clean.java")
        _git(self.repo, "commit", "-q", "-m", "clean")

        result = self._run_guard()
        self.assertEqual(result.returncode, 0, msg=result.stdout + result.stderr)

    def test_seeded_blocked_token_blocks_the_branch(self):
        with open(os.path.join(self.repo, "Leak.java"), "w", encoding="utf-8") as fh:
            fh.write("class Leak {\n  String x = \"%s\";\n}\n" % BLOCKED_TOKEN)
        _git(self.repo, "add", "Leak.java")
        _git(self.repo, "commit", "-q", "-m", "leak")

        result = self._run_guard()
        self.assertEqual(result.returncode, 1, msg=result.stdout + result.stderr)
        self.assertIn("Leak.java", result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_missing_blocked_hashes_file_is_a_usage_error(self):
        os.remove(self.blocked_file)
        result = self._run_guard()
        self.assertEqual(result.returncode, 2, msg=result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
