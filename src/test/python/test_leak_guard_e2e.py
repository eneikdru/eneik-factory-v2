"""End-to-end test of the local verification runner.

BARCAN-TAG-06: executes the real runner on a repository containing a leak and
asserts the run aborts before commit, reporting file and line without printing
the blocked value.
"""

import os
import shutil
import subprocess
import sys
import tempfile
import unittest


REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
RUNNER = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


class LocalVerificationRunnerE2ETest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        self.salt = "e2e-salt"
        self.token = "ENT-007"
        self.blocked_file = os.path.join(self.tmp, "blocked_hashes.json")
        digest = self._digest(self.token, self.salt)
        with open(self.blocked_file, "w", encoding="utf-8") as handle:
            handle.write('{"hashes": ["%s"]}' % digest)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    @staticmethod
    def _digest(token, salt):
        import hashlib
        return hashlib.sha256((salt + ":" + token).encode("utf-8")).hexdigest()

    def _run(self, target_dir):
        return subprocess.run(
            [sys.executable, RUNNER, "--root", target_dir, "--blocked", self.blocked_file, "--salt", self.salt],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leak_aborts_before_commit(self):
        leaky = os.path.join(self.tmp, "src")
        os.makedirs(leaky)
        with open(os.path.join(leaky, "leak.txt"), "w", encoding="utf-8") as handle:
            handle.write("first line\nsecond line leaks ENT-007\n")
        result = self._run(self.tmp)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("leak.txt", result.stdout + result.stderr)
        self.assertIn("2", result.stdout + result.stderr)

    def test_leak_output_does_not_print_blocked_value(self):
        leaky = os.path.join(self.tmp, "src")
        os.makedirs(leaky)
        with open(os.path.join(leaky, "leak.txt"), "w", encoding="utf-8") as handle:
            handle.write("leaks ENT-007\n")
        result = self._run(self.tmp)
        self.assertNotIn(self.token, result.stdout + result.stderr)

    def test_clean_repo_passes(self):
        clean = os.path.join(self.tmp, "src")
        os.makedirs(clean)
        with open(os.path.join(clean, "clean.txt"), "w", encoding="utf-8") as handle:
            handle.write("nothing here\n")
        result = self._run(self.tmp)
        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main()
