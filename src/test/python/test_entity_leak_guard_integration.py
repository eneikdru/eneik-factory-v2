import hashlib
import importlib.util
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()

FIXED_SALT = "integration-salt-0002"
SEEDED_BLOCKED_TOKEN = "Seeded-Blocked-Entity-007"


def _digest(token: str, salt: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


class RegistryAuditIntegrationTest(unittest.TestCase):
    """Integration: registry + audit gate over a fixture branch tree."""

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.blocked_file = self.root / "blocked_hashes.json"
        self.blocked_file.write_text(
            "{\"salt\": \"%s\", \"hashes\": [\"%s\"]}"
            % (FIXED_SALT, _digest(SEEDED_BLOCKED_TOKEN, FIXED_SALT)),
            encoding="utf-8",
        )
        self.branch = self.root / "branch"
        self.branch.mkdir()

    def tearDown(self):
        self._tmp.cleanup()

    def _write(self, rel: str, body: str) -> Path:
        path = self.branch / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body, encoding="utf-8")
        return path

    def test_seeded_blocked_token_produces_blocked_outcome(self):
        self._write("src/main/java/Example.java", "class Example {}\n")
        self._write("docs/notes.md", "mentions %s inline\n" % SEEDED_BLOCKED_TOKEN)
        leaks = guard.scan_paths(sorted(self.branch.rglob("*")), self.blocked_file)
        outcome = guard.audit_outcome(leaks, [])
        self.assertEqual(outcome, "BLOCKED")
        self.assertEqual(guard.exit_code_for(leaks, []), guard.EXIT_LEAK_DETECTED)

    def test_clean_branch_produces_allowed_outcome(self):
        self._write("src/main/java/Example.java", "class Example {}\n")
        self._write("docs/notes.md", "no entity names here\n")
        leaks = guard.scan_paths(sorted(self.branch.rglob("*")), self.blocked_file)
        outcome = guard.audit_outcome(leaks, [])
        self.assertEqual(outcome, "ALLOWED")
        self.assertEqual(guard.exit_code_for(leaks, []), 0)

    def test_blocked_outcome_reports_offending_file_and_line(self):
        self._write("docs/notes.md", "line one\nline two %s\n" % SEEDED_BLOCKED_TOKEN)
        leaks = guard.scan_paths(sorted(self.branch.rglob("*")), self.blocked_file)
        rendered = guard.render_report(leaks, [])
        self.assertIn("docs/notes.md", rendered)
        self.assertIn(":2", rendered)
        self.assertNotIn(SEEDED_BLOCKED_TOKEN, rendered)

    def test_cli_exit_code_matches_audit_outcome(self):
        self._write("docs/notes.md", "mentions %s inline\n" % SEEDED_BLOCKED_TOKEN)
        result = subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--blocked-hashes",
                str(self.blocked_file),
                "--root",
                str(self.branch),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, guard.EXIT_LEAK_DETECTED)
        self.assertNotIn(SEEDED_BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(SEEDED_BLOCKED_TOKEN, result.stderr)


if __name__ == "__main__":
    unittest.main()
