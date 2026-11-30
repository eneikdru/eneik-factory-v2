import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    "scripts",
    "entity_leak_guard.py",
)


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class OperatorJourneyEndToEndTest(unittest.TestCase):
    """E2E: local verification runner aborts before commit on a leak (AC3)."""

    def setUp(self):
        self.guard = _load_guard_module()
        self.salt = "fixed-e2e-salt"
        self.blocked_token = "ENT-042"
        self.blocked_digest = self.guard.salted_digest(self.salt, self.blocked_token)

    def _run_guard(self, root, blocked_hashes_path):
        return subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                root,
                "--salt",
                self.salt,
                "--blocked-hashes",
                blocked_hashes_path,
            ],
            capture_output=True,
            text=True,
        )

    def test_leak_aborts_run_and_reports_file_and_line_without_value(self):
        with tempfile.TemporaryDirectory() as root:
            blocked_hashes_path = os.path.join(root, "blocked_hashes.json")
            with open(blocked_hashes_path, "w", encoding="utf-8") as handle:
                handle.write('{"hashes": ["' + self.blocked_digest + '"]}')

            offending = os.path.join(root, "src", "main", "java", "Leak.java")
            os.makedirs(os.path.dirname(offending), exist_ok=True)
            with open(offending, "w", encoding="utf-8") as handle:
                handle.write("class Leak {\n")
                handle.write("  // " + self.blocked_token + "\n")
                handle.write("}\n")

            completed = self._run_guard(root, blocked_hashes_path)

            self.assertNotEqual(completed.returncode, 0, "run must abort before commit")
            combined = completed.stdout + completed.stderr
            self.assertIn("Leak.java", combined)
            self.assertIn(":2", combined)
            self.assertNotIn(self.blocked_token, combined, "blocked value must never be printed")

    def test_clean_repository_allows_run(self):
        with tempfile.TemporaryDirectory() as root:
            blocked_hashes_path = os.path.join(root, "blocked_hashes.json")
            with open(blocked_hashes_path, "w", encoding="utf-8") as handle:
                handle.write('{"hashes": ["' + self.blocked_digest + '"]}')

            clean = os.path.join(root, "src", "main", "java", "Clean.java")
            os.makedirs(os.path.dirname(clean), exist_ok=True)
            with open(clean, "w", encoding="utf-8") as handle:
                handle.write("class Clean {}\n")

            completed = self._run_guard(root, blocked_hashes_path)
            self.assertEqual(completed.returncode, 0)


if __name__ == "__main__":
    unittest.main()
