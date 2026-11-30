"""End-to-end tests for the local verification runner.

The runner is executed on a real temporary repository containing a leak; the run
must abort before commit and the operator must see the offending file and line
without the blocked value being printed.
"""

from __future__ import annotations

import io
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

from tools.leakguard.guard import EXIT_ALLOWED, EXIT_BLOCKED, LeakGuard
from tools.leakguard.runner import run

SALT = "fixed-test-salt"
BLOCKED = "RealPersonName"


class RunnerEndToEndTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        probe = LeakGuard(salt=SALT, digests=[])
        self.registry_path = os.path.join(self.root, "registry.txt")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            handle.write(f"ENT-001 SLOT-00 {probe.digest(BLOCKED)}\n")

    def _write(self, name: str, content: str) -> str:
        path = os.path.join(self.root, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return path

    def test_leak_aborts_and_reports_location_without_value(self) -> None:
        leak_path = self._write("leak.py", f"line one\nvalue = '{BLOCKED}'\n")
        stderr = io.StringIO()
        with redirect_stderr(stderr), redirect_stdout(io.StringIO()):
            code = run(self.registry_path, SALT, [leak_path])
        self.assertEqual(code, EXIT_BLOCKED)
        output = stderr.getvalue()
        self.assertIn(f"{leak_path}:2", output)
        self.assertNotIn(BLOCKED, output)

    def test_clean_repository_passes(self) -> None:
        clean_path = self._write("clean.py", "ENT-001 SLOT-00\n")
        stdout = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(io.StringIO()):
            code = run(self.registry_path, SALT, [clean_path])
        self.assertEqual(code, EXIT_ALLOWED)
        self.assertIn("clean", stdout.getvalue())


if __name__ == "__main__":  # pragma: no cover
    unittest.main()
