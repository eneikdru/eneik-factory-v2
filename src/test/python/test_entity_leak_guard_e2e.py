"""End-to-end operator journey for the local verification runner.

BARCAN-TAG-06: run the real runner as a subprocess against a repository that
contains a leak. The run must abort before commit, and the operator must see
the offending file and line without the blocked value being printed.
"""

import hashlib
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


class EndToEndOperatorJourneyTest(unittest.TestCase):

    def setUp(self):
        self.salt = "fixed-e2e-salt"
        self.blocked_token = "ENT-042"
        self.blocked_digest = hashlib.sha256(
            (self.salt + self.blocked_token).encode("utf-8")
        ).hexdigest()
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-e2e-")

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _write(self, relpath, content):
        full = os.path.join(self.tmpdir, relpath)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def _run(self):
        env = dict(os.environ)
        env["ENTITY_LEAK_SALT"] = self.salt
        env["ENTITY_LEAK_BLOCKED_HASHES"] = self.blocked_digest
        return subprocess.run(
            [sys.executable, GUARD_PATH, "--root", self.tmpdir],
            capture_output=True,
            text=True,
            env=env,
            timeout=60,
        )

    def test_leak_aborts_run_before_commit(self):
        self._write("src/leaky.py", "x = 1\nsecret = 'ENT-042'\n")
        completed = self._run()
        self.assertNotEqual(completed.returncode, 0)

    def test_operator_sees_offending_file_and_line(self):
        self._write("src/leaky.py", "x = 1\nsecret = 'ENT-042'\n")
        completed = self._run()
        combined = completed.stdout + completed.stderr
        self.assertIn("src/leaky.py", combined)
        self.assertIn("2", combined)

    def test_blocked_value_is_never_printed(self):
        self._write("src/leaky.py", "secret = 'ENT-042'\n")
        completed = self._run()
        combined = completed.stdout + completed.stderr
        self.assertNotIn(self.blocked_token, combined)

    def test_clean_repository_passes(self):
        self._write("src/clean.py", "x = 1\n")
        completed = self._run()
        self.assertEqual(completed.returncode, 0)


if __name__ == "__main__":
    unittest.main()
