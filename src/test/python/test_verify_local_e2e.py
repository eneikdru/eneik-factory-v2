"""End-to-end test of the operator journey through scripts/verify-local.sh.

Covers the Acceptance Criteria:
  * running the local verification runner on a repository containing a leak
    aborts before commit, and the operator sees the offending file and line
    without the blocked value being printed.
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
VERIFY = os.path.join(SCRIPTS_DIR, "verify-local.sh")

sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


SALT = "e2e-salt"
BLOCKED_TOKEN = "LeakyName"


class VerifyLocalE2ETest(unittest.TestCase):
    def _make_repo(self, files: dict) -> tempfile.TemporaryDirectory:
        tmp = tempfile.TemporaryDirectory()
        for rel, content in files.items():
            full = os.path.join(tmp.name, rel)
            parent = os.path.dirname(full)
            if parent:
                os.makedirs(parent, exist_ok=True)
            with open(full, "w", encoding="utf-8") as handle:
                handle.write(content)
        return tmp

    def _write_blocked(self, root: str) -> str:
        path = os.path.join(root, "blocked.sha256")
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(guard.salted_digest(BLOCKED_TOKEN, SALT) + "\n")
        return path

    def _run(self, root: str, blocked_path: str) -> subprocess.CompletedProcess:
        env = dict(os.environ)
        env["BLOCKED_LIST"] = blocked_path
        env["ENTITY_LEAK_SALT"] = SALT
        env["PYTHON_BIN"] = sys.executable
        return subprocess.run(
            ["bash", VERIFY, "--root", root],
            capture_output=True,
            text=True,
            env=env,
            cwd=root,
        )

    def test_leak_aborts_and_hides_value(self) -> None:
        tmp = self._make_repo({
            "src/main/App.java": "class App {}\n",
            "docs/leak.md": "first line\nname: LeakyName\n",
        })
        try:
            blocked_path = self._write_blocked(tmp.name)
            proc = self._run(tmp.name, blocked_path)
        finally:
            tmp.cleanup()

        self.assertEqual(proc.returncode, 1, msg=proc.stderr)
        combined = proc.stdout + proc.stderr
        self.assertIn("docs/leak.md", combined)
        self.assertIn(":2:", combined)
        self.assertNotIn(BLOCKED_TOKEN, combined)
        self.assertIn("ABORT", combined)

    def test_clean_repo_passes(self) -> None:
        tmp = self._make_repo({
            "src/main/App.java": "class App {}\n",
            "docs/notes.md": "owner is ENT-007\n",
        })
        try:
            blocked_path = self._write_blocked(tmp.name)
            proc = self._run(tmp.name, blocked_path)
        finally:
            tmp.cleanup()

        self.assertEqual(proc.returncode, 0, msg=proc.stderr)
        self.assertIn("OK", proc.stderr)

    def test_missing_blocked_list_is_config_error(self) -> None:
        tmp = self._make_repo({"src/main/App.java": "class App {}\n"})
        try:
            proc = self._run(tmp.name, os.path.join(tmp.name, "does-not-exist.sha256"))
        finally:
            tmp.cleanup()

        self.assertEqual(proc.returncode, 2)


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
