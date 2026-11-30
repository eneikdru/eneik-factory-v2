"""End-to-end operator journey for the local verification runner.

BARCAN-TAG-06: run the real guard entry point as a subprocess against a
repository containing a leak. The run must abort before commit and the
operator must see the offending file and line, without the blocked value
being printed.
"""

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

FIXED_SALT = "e2e-fixed-salt"


def _salted_digest(token, salt):
    import hashlib

    return hashlib.sha256((salt + ":" + token).encode("utf-8")).hexdigest()


class OperatorJourneyE2ETest(unittest.TestCase):

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        self.addCleanup(shutil.rmtree, self.root, True)

    def _write(self, relative_path, content):
        absolute = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(absolute), exist_ok=True)
        with open(absolute, "w", encoding="utf-8") as handle:
            handle.write(content)

    def _run(self):
        blocked_file = os.path.join(self.root, "blocked_hashes.txt")
        with open(blocked_file, "w", encoding="utf-8") as handle:
            handle.write(_salted_digest("ENT-001", FIXED_SALT) + "\n")
        return subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                self.root,
                "--blocked-hashes",
                blocked_file,
                "--salt",
                FIXED_SALT,
                "--token",
                "ENT-001",
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leaking_repository_aborts_before_commit(self):
        self._write("src/leaky.py", "first\nvalue = 'ENT-001'\n")
        completed = self._run()
        self.assertNotEqual(completed.returncode, 0)

    def test_operator_sees_offending_file_and_line(self):
        self._write("src/leaky.py", "first\nvalue = 'ENT-001'\n")
        completed = self._run()
        combined = completed.stdout + completed.stderr
        self.assertIn("src/leaky.py", combined)
        self.assertIn("2", combined)

    def test_operator_never_sees_the_blocked_value(self):
        self._write("src/leaky.py", "first\nvalue = 'ENT-001'\n")
        completed = self._run()
        combined = completed.stdout + completed.stderr
        self.assertNotIn("ENT-001", combined)

    def test_clean_repository_exits_zero(self):
        self._write("src/clean.py", "value = 'ENT-002'\n")
        completed = self._run()
        self.assertEqual(completed.returncode, 0)


if __name__ == "__main__":
    unittest.main()
