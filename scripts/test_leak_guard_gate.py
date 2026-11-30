"""Falsification tests for the leak guard gate.

These tests prove the gate is reachable from its own defect (ACP-108):
- a leaking change aborts with a non-zero exit and points at the report;
- a missing guard fails closed;
- an unexpected guard exit code fails closed;
- a clean change passes and records the verdict and duration.
"""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

_SCRIPT_DIR = Path(__file__).resolve().parent
if str(_SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPT_DIR))

from leak_guard_gate import (  # noqa: E402
    GATE_GUARD_UNAVAILABLE,
    GATE_GUARD_UNEXPECTED,
    GATE_LEAK,
    GATE_PASS,
    run_leak_guard_gate,
)


class LeakGuardGateTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmp = Path(self._tmp.name)
        self.report = self.tmp / "report.json"

    def _write_guard(self, body: str) -> Path:
        guard = self.tmp / "guard.py"
        guard.write_text(body, encoding="utf-8")
        return guard

    def test_clean_change_passes_and_records_duration(self) -> None:
        guard = self._write_guard("import sys\nsys.exit(0)\n")
        result = run_leak_guard_gate(
            ["src"], guard_path=guard, report_path=self.report
        )
        self.assertEqual(result.exit_code, GATE_PASS)
        self.assertTrue(result.passed)
        self.assertGreaterEqual(result.duration_seconds, 0.0)
        self.assertIn("PASS", result.summary_line())
        self.assertIn(str(self.report), result.summary_line())

    def test_leak_aborts_with_nonzero_and_points_at_report(self) -> None:
        guard = self._write_guard("import sys\nsys.exit(1)\n")
        result = run_leak_guard_gate(
            ["src"], guard_path=guard, report_path=self.report
        )
        self.assertEqual(result.exit_code, GATE_LEAK)
        self.assertFalse(result.passed)
        self.assertIn(str(self.report), result.message)

    def test_missing_guard_fails_closed(self) -> None:
        missing = self.tmp / "does_not_exist.py"
        result = run_leak_guard_gate(
            ["src"], guard_path=missing, report_path=self.report
        )
        self.assertEqual(result.exit_code, GATE_GUARD_UNAVAILABLE)
        self.assertFalse(result.passed)

    def test_unexpected_guard_code_fails_closed(self) -> None:
        guard = self._write_guard("import sys\nsys.exit(42)\n")
        result = run_leak_guard_gate(
            ["src"], guard_path=guard, report_path=self.report
        )
        self.assertEqual(result.exit_code, GATE_GUARD_UNEXPECTED)
        self.assertFalse(result.passed)


if __name__ == "__main__":
    unittest.main()
