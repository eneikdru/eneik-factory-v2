"""End-to-end test of the operator journey.

When the local verification runner is executed on a repository containing a
leak, the run aborts before commit and the operator sees the offending file and
line without the blocked value being printed.
"""

import os
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPTS = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", "scripts"))


class VerifyRunnerE2ETest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="verify-e2e-")
        self.addCleanup(shutil.rmtree, self.root, True)
        shutil.copytree(SCRIPTS, os.path.join(self.root, "scripts"))
        self.blocked = "e2e-blocked-token"
        self.salt = "eneik-anonymisation-v1"
        import hashlib
        digest = hashlib.sha256((self.salt + self.blocked).encode("utf-8")).hexdigest()
        with open(os.path.join(self.root, "scripts", "entity_blocklist.txt"), "w", encoding="utf-8") as handle:
            handle.write(digest + "\n")

    def _run(self):
        env = dict(os.environ)
        env["ENTITY_SALT"] = self.salt
        return subprocess.run(
            ["bash", os.path.join(self.root, "scripts", "verify.sh"), self.root],
            capture_output=True, text=True, env=env,
        )

    def test_leak_aborts_and_reports_location_without_value(self):
        leak_path = os.path.join(self.root, "src", "leaky.py")
        os.makedirs(os.path.dirname(leak_path))
        with open(leak_path, "w", encoding="utf-8") as handle:
            handle.write("ok = 1\nname = '%s'\n" % self.blocked)

        result = self._run()
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("ABORTED before commit", result.stderr)
        self.assertIn("src/leaky.py:2", result.stderr)
        self.assertNotIn(self.blocked, result.stdout + result.stderr)

    def test_clean_repository_passes(self):
        clean_path = os.path.join(self.root, "src", "clean.py")
        os.makedirs(os.path.dirname(clean_path))
        with open(clean_path, "w", encoding="utf-8") as handle:
            handle.write("name = 'ENT-001'\n")

        result = self._run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("clean", result.stdout)


if __name__ == "__main__":
    unittest.main()
