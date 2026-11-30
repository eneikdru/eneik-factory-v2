"""Shared hard-blocking gate around scripts/entity_leak_guard.py.

Both scripts/audit_pr.py (CI path) and LocalVerificationRunner (local path)
invoke the guard through this module so that the two runners cannot drift
apart: same invocation, same exit-code semantics, same report path.

The gate fails CLOSED. If the guard script is missing, not executable, or
returns an unexpected exit code, the gate reports failure rather than
silently passing.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Optional, Sequence

# Exit codes used by the guard itself (see scripts/entity_leak_guard.py).
GUARD_CLEAN = 0
GUARD_LEAK = 1

# Gate-level exit codes. Deliberately distinct from the guard's own codes so
# that a caller can tell "the guard found a leak" apart from "the guard could
# not be run at all".
GATE_PASS = 0
GATE_LEAK = 1
GATE_GUARD_UNAVAILABLE = 2
GATE_GUARD_UNEXPECTED = 3

DEFAULT_GUARD_PATH = Path("scripts") / "entity_leak_guard.py"
DEFAULT_REPORT_PATH = Path("reports") / "entity_leak_guard_report.json"


@dataclass(frozen=True)
class GateResult:
    """Outcome of one guard invocation."""

    exit_code: int
    guard_exit_code: Optional[int]
    report_path: Path
    duration_seconds: float
    message: str

    @property
    def passed(self) -> bool:
        return self.exit_code == GATE_PASS

    def summary_line(self) -> str:
        verdict = "PASS" if self.passed else "FAIL"
        return (
            f"entity_leak_guard: {verdict} "
            f"(gate_exit={self.exit_code}, "
            f"guard_exit={self.guard_exit_code}, "
            f"duration={self.duration_seconds:.3f}s, "
            f"report={self.report_path})"
        )


def _resolve_guard_path(guard_path: Optional[Path]) -> Path:
    if guard_path is not None:
        return Path(guard_path)
    return DEFAULT_GUARD_PATH


def _resolve_report_path(report_path: Optional[Path]) -> Path:
    if report_path is not None:
        return Path(report_path)
    return DEFAULT_REPORT_PATH


def run_leak_guard_gate(
    target_paths: Sequence[str],
    guard_path: Optional[Path] = None,
    report_path: Optional[Path] = None,
    python_executable: Optional[str] = None,
) -> GateResult:
    """Run the leak guard as a hard blocking gate.

    ``target_paths`` are the files/directories the guard should scan. The
    guard is invoked as a subprocess so that a crash inside the guard cannot
    be mistaken for a clean pass.
    """

    resolved_guard = _resolve_guard_path(guard_path)
    resolved_report = _resolve_report_path(report_path)
    interpreter = python_executable or sys.executable

    if not resolved_guard.is_file():
        return GateResult(
            exit_code=GATE_GUARD_UNAVAILABLE,
            guard_exit_code=None,
            report_path=resolved_report,
            duration_seconds=0.0,
            message=(
                f"leak guard missing at {resolved_guard}; failing closed "
                f"(no report produced)"
            ),
        )

    resolved_report.parent.mkdir(parents=True, exist_ok=True)

    command = [
        interpreter,
        str(resolved_guard),
        "--report",
        str(resolved_report),
        "--",
        *[str(p) for p in target_paths],
    ]

    started = time.monotonic()
    try:
        completed = subprocess.run(
            command,
            check=False,
            capture_output=True,
            text=True,
        )
    except OSError as exc:
        duration = time.monotonic() - started
        return GateResult(
            exit_code=GATE_GUARD_UNAVAILABLE,
            guard_exit_code=None,
            report_path=resolved_report,
            duration_seconds=duration,
            message=(
                f"leak guard could not be executed ({exc}); failing closed"
            ),
        )

    duration = time.monotonic() - started
    guard_code = completed.returncode

    if guard_code == GUARD_CLEAN:
        return GateResult(
            exit_code=GATE_PASS,
            guard_exit_code=guard_code,
            report_path=resolved_report,
            duration_seconds=duration,
            message=f"leak guard clean; report at {resolved_report}",
        )

    if guard_code == GUARD_LEAK:
        return GateResult(
            exit_code=GATE_LEAK,
            guard_exit_code=guard_code,
            report_path=resolved_report,
            duration_seconds=duration,
            message=(
                "leak guard detected a blocked token; "
                f"see report at {resolved_report}"
            ),
        )

    return GateResult(
        exit_code=GATE_GUARD_UNEXPECTED,
        guard_exit_code=guard_code,
        report_path=resolved_report,
        duration_seconds=duration,
        message=(
            f"leak guard returned unexpected exit code {guard_code}; "
            f"failing closed (report at {resolved_report})"
        ),
    )


def main(argv: Optional[Sequence[str]] = None) -> int:
    """CLI entry point so the gate can be exercised directly."""

    args = list(sys.argv[1:] if argv is None else argv)
    if not args:
        args = ["."]

    result = run_leak_guard_gate(args)
    print(result.summary_line())
    if not result.passed:
        print(result.message, file=sys.stderr)
    return result.exit_code


if __name__ == "__main__":
    raise SystemExit(main())
