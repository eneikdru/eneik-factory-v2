"""Integration tests: registry + audit integration for the leak guard.

Covers Acceptance Criterion 2:
  - a fixture branch with a seeded blocked token produces a blocked PR outcome
  - a clean branch produces an allowed outcome

The fixture repository is created in a temp directory with a fixed salt so
the outcome is reproducible.
"""

import importlib.util
import os
import subprocess
import tempfile
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(__file__)))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class RegistryAuditIntegrationTest(unittest.TestCase):

    SALT = "fixed-integration-salt-0001"
    BLOCKED = "ENT-042"

    def setUp(self):
        self.guard = _load_guard()
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        self._git("init", "-q")
        self._git("config", "user.email", "qa@example.invalid")
        self._git("config", "user.name", "QA")
        self.blocked_digest = self.guard.salted_digest(self.BLOCKED, self.SALT)

    def tearDown(self):
        self.tmp.cleanup()

    def _git(self, *args):
        subprocess.run(
            ["git", *args], cwd=self.repo, check=True,
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )

    def _write(self, rel, content):
        path = os.path.join(self.repo, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(content)

    def _scan(self):
        return self.guard.scan_repository(
            root=self.repo,
            blocked_digests={self.blocked_digest},
            salt=self.SALT,
        )

    def test_clean_branch_is_allowed(self):
        self._write("src/Clean.java", "public class Clean { }\n")
        self._git("add", ".")
        self._git("commit", "-q", "-m", "clean")
        result = self._scan()
        self.assertFalse(result.matched)
        self.assertEqual(self.guard.exit_code_for(result.matched, False), 0)

    def test_seeded_blocked_token_blocks_pr(self):
        self._write("src/Leak.java", "String x = \"" + self.BLOCKED + "\";\n")
        self._git("add", ".")
        self._git("commit", "-q", "-m", "leak")
        result = self._scan()
        self.assertTrue(result.matched)
        self.assertNotEqual(self.guard.exit_code_for(result.matched, False), 0)
        self.assertNotIn(self.BLOCKED, repr(result))


if __name__ == "__main__":
    unittest.main()
