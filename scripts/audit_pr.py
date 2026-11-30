#!/usr/bin/env python3
"""PR audit gate.

Runs the entity leak guard as a hard blocking step before a PR may be opened.
Fails closed: if the guard is missing, disabled, or returns an unexpected exit
code, this script exits non-zero instead of passing silently.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path(__file__).resolve().parent / "entity_leak_guard.py"
DEFAULT_REPORT = Path("build") / "entity-leak-guard-report.json"
EXPECTED_PASS_CODE = 0
EXPECTED_FAIL_CODE = 1


def run_guard(report_path: Path) -> tuple[int, float]:
    if not GUARD_SCRIPT.is_file():
        print(
            f"[audit_pr] FAIL-CLOSED: entity leak guard not found at {GUARD_SCRIPT}",
            file=sys.stderr,
        )
        return 127, 0.0

    report_path.parent.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)],
            check=False,
        )
    except OSError as exc:
        print(f"[audit_pr] FAIL-CLOSED: could not execute guard: {exc}", file=sys.stderr)
        return 126, time.monotonic() - started
    duration = time.monotonic() - started
    return completed.returncode, duration


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blocking PR audit gate")
    parser.add_argument(
        "--report",
        type=Path,
        default=DEFAULT_REPORT,
        help="Path to the entity leak guard report",
    )
    args = parser.parse_args(argv)

    code, duration = run_guard(args.report)

    if code == EXPECTED_PASS_CODE:
        print(
            f"[audit_pr] PASS: entity leak guard verdict=pass duration={duration:.3f}s "
            f"report={args.report}"
        )
        return 0

    if code == EXPECTED_FAIL_CODE:
        print(
            f"[audit_pr] BLOCKED: entity leak guard detected a leak "
            f"(exit={code}) report={args.report}",
            file=sys.stderr,
        )
        return code

    print(
        f"[audit_pr] FAIL-CLOSED: entity leak guard returned unexpected exit code "
        f"{code}; see report={args.report}",
        file=sys.stderr,
    )
    return 2


if __name__ == "__main__":
    sys.exit(main())
