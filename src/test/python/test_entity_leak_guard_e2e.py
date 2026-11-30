"""End-to-end test of the local verification runner.

Covers Acceptance Criterion 3:
  - running the local verification runner on a repository containing a leak
    aborts before commit
  - the operator sees the offending file and line
  - the blocked value is never printed
"""

import hashlib
import importlib.util
import os
import shutil
import subprocess
import tempfile
import unittest

GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()

FIXED_SALT = "e2e-salt-0001"


def _digest(value, salt=FIXED_SALT):
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


class LocalVerificationRunnerE2ETest(unittest.TestCase):

    def setUp(self):
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-e2e-")
        self.blocked_file = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(self.blocked_file, "w", encoding="utf-8") as handle:
            handle.write('{"salt": "%s", "hashes": ["%s"]}\n' % (FIXED_SALT, _digest("ENT-013")))

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def test_runner_aborts_before_commit_and_reports_location(self):
        leaky = os.path.join(self.tmpdir, "src", "leaky.txt")
        os.makedirs(os.path.dirname(leaky))
        with open(leaky, "w", encoding="utf-8") as handle:
            handle.write("line one\nline two ENT-013\n")

        result = subprocess.run(
            ["python3", GUARD_PATH, "--root", self.tmpdir, "--blocked", self.blocked_file],
            capture_output=True,
            text=True,
        )

        self.assertNotEqual(result.returncode, 0, "runner must abort before commit")
        self.assertIn("src/leaky.txt", result.stdout + result.stderr)
        self.assertIn(":2", result.stdout + result.stderr)
        self.assertNotIn("ENT-013", result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
