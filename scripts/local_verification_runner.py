#!/usr/bin/env python3
"""LocalVerificationRunner.

Runs the same blocking leak-guard gate as CI so a leaking change cannot
reach a PR from a developer machine either. The runner must produce the
same exit code and reference the same report path as scripts/audit_pr.py.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("build/leak-guard-report.json")

GUARD_PASS = 0
GUARD_LEAK = 1


def run_leak_guard(report_path: Path) -> tuple[int, float]:
    """Run the leak guard, returning (exit_code, duration_seconds).

    Fails closed on a missing guard or an unexpected exit code.
    """
    if not GUARD_SCRIPT.is_file():
        print(
            f"[local-verify] FAIL: leak guard missing at {GUARD_SCRIPT}; "
            "refusing to pass without the blocking gate.",
            file=sys.stderr,
        )
        return 2, 0.0

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    started = time.monotonic()
    try:
        completed = subprocess.run(cmd, check=False)
    except OSError as exc:
        print(
            f"[local-verify] FAIL: could not execute leak guard: {exc}",
            file=sys.stderr,
        )
        return 2, time.monotonic() - started
    duration = time.monotonic() - started

    code = completed.returncode
    if code == GUARD_PASS:
        print(
            f"[local-verify] leak guard passed in {duration:.3f}s; "
            f"report: {report_path}"
        )
        return 0, duration
    if code == GUARD_LEAK:
        print(
            f"[local-verify] FAIL: leak guard detected a blocked token; "
            f"see report: {report_path}",
            file=sys.stderr,
        )
        return code, duration

    print(
        f"[local-verify] FAIL: leak guard returned unexpected exit code {code}; "
        f"failing closed. Report: {report_path}",
        file=sys.stderr,
    )
    return 2, duration


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
    parser.add_argument(
        "--report",
        default=os.environ.get("LEAK_GUARD_REPORT", str(DEFAULT_REPORT)),
        help="Path to the leak guard report file.",
    )
    args = parser.parse_args(argv)

    report_path = Path(args.report)
    code, duration = run_leak_guard(report_path)
    print(
        f"[local-verify] summary: guard_verdict={'pass' if code == 0 else 'fail'} "
        f"duration={duration:.3f}s report={report_path}"
    )
    return code


if __name__ == "__main__":
    sys.exit(main())
