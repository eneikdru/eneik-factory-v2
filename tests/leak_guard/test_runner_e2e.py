"""End-to-end test of the operator journey.

Runs the local verification runner on a temporary repository containing a
leak and asserts the run aborts before commit and reports the offending file
and line without printing the blocked value.
"""

import io
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

from tools.leak_guard import runner
from tools.leak_guard.guard import EXIT_CLEAN, EXIT_LEAK, GuardConfig, digest_token

SALT = "e2e-salt"
BLOCKED_VALUE = "Initech Holdings"
ENTITY_ID = "ENT-007"


class RunnerE2ETests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry_path = "blocked_registry.tsv"
        digest = digest_token(BLOCKED_VALUE, SALT)
        with open(os.path.join(self.root, self.registry_path), "w", encoding="utf-8") as handle:
            handle.write("{0}\t{1}\n".format(ENTITY_ID, digest))
        self.config = GuardConfig(salt=SALT)

    def tearDown(self):
        self.tmp.cleanup()

    def _write(self, name, content):
        path = os.path.join(self.root, name)
        os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return name

    def test_leak_aborts_before_commit(self):
        target = self._write("src/leak.py", "line one\npartner = '{0}'\n".format(BLOCKED_VALUE))
        result = runner.run(
            repo_root=self.root,
            registry_path=self.registry_path,
            files=[target],
            config=self.config,
        )
        self.assertTrue(result.blocked)
        self.assertEqual(result.exit_code, EXIT_LEAK)
        rendered = result.render()
        self.assertIn("src/leak.py:2", rendered)
        self.assertNotIn(BLOCKED_VALUE, rendered)

    def test_clean_repo_passes(self):
        target = self._write("src/clean.py", "partner = 'ENT-007'\n")
        result = runner.run(
            repo_root=self.root,
            registry_path=self.registry_path,
            files=[target],
            config=self.config,
        )
        self.assertFalse(result.blocked)
        self.assertEqual(result.exit_code, EXIT_CLEAN)

    def test_main_returns_leak_exit_and_hides_value(self):
        target = self._write("src/leak.py", BLOCKED_VALUE + "\n")
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = runner.main(
                [
                    "--repo-root",
                    self.root,
                    "--registry",
                    self.registry_path,
                    target,
                ]
            )
        self.assertEqual(code, EXIT_LEAK)
        combined = stdout.getvalue() + stderr.getvalue()
        self.assertIn("src/leak.py:1", combined)
        self.assertIn("aborting before commit", combined)
        self.assertNotIn(BLOCKED_VALUE, combined)


if __name__ == "__main__":
    unittest.main()
