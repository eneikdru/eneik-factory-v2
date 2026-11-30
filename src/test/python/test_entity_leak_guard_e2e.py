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

FIXED_SALT = "e2e-salt-0003"
E2E_BLOCKED_TOKEN = "E2E-Blocked-Operator-Entity"


def _digest(token: str, salt: str) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


class OperatorJourneyE2ETest(unittest.TestCase):
    """E2E: operator runs the local verification runner on a leaking repo."""

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.repo = self.root / "repo"
        self.repo.mkdir()
        self.blocked_file = self.root / "blocked_hashes.json"
        self.blocked_file.write_text(
            "{\"salt\": \"%s\", \"hashes\": [\"%s\"]}"
            % (FIXED_SALT, _digest(E2E_BLOCKED_TOKEN, FIXED_SALT)),
            encoding="utf-8",
        )

    def tearDown(self):
        self._tmp.cleanup()

    def _run_guard(self):
        return subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--blocked-hashes",
                str(self.blocked_file),
                "--root",
                str(self.repo),
            ],
            capture_output=True,
            text=True,
        )

    def test_run_aborts_before_commit_on_leak(self):
        leaky = self.repo / "src" / "Leaky.java"
        leaky.parent.mkdir(parents=True, exist_ok=True)
        leaky.write_text("// owner: %s\n" % E2E_BLOCKED_TOKEN, encoding="utf-8")

        result = self._run_guard()

        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(result.returncode, guard.EXIT_LEAK_DETECTED)

    def test_operator_sees_offending_file_and_line(self):
        leaky = self.repo / "src" / "Leaky.java"
        leaky.parent.mkdir(parents=True, exist_ok=True)
        leaky.write_text("line one\nline two\n// owner: %s\n" % E2E_BLOCKED_TOKEN, encoding="utf-8")

        result = self._run_guard()
        combined = result.stdout + result.stderr

        self.assertIn("Leaky.java", combined)
        self.assertIn(":3", combined)

    def test_blocked_value_is_never_printed(self):
        leaky = self.repo / "src" / "Leaky.java"
        leaky.parent.mkdir(parents=True, exist_ok=True)
        leaky.write_text("// owner: %s\n" % E2E_BLOCKED_TOKEN, encoding="utf-8")

        result = self._run_guard()
        combined = result.stdout + result.stderr

        self.assertNotIn(E2E_BLOCKED_TOKEN, combined)

    def test_clean_repository_passes(self):
        clean = self.repo / "src" / "Clean.java"
        clean.parent.mkdir(parents=True, exist_ok=True)
        clean.write_text("class Clean {}\n", encoding="utf-8")

        result = self._run_guard()

        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main()
