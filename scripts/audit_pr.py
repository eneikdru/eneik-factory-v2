#!/usr/bin/env python3
"""PR audit script.

Runs the entity leak guard as a hard blocking gate before a PR is opened.
If the guard is missing, disabled, or returns an unexpected exit code, the
audit aborts with a non-zero exit and a message pointing at the guard report.

Exit codes:
  0  - audit passed (guard verdict recorded)
  1  - guard rejected the change (blocked token found)
  2  - guard missing, disabled, or returned an unexpected code (fail closed)
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("build/leak-guard-report.json")


def run_guard(report_path: Path) -> tuple[int, float]:
    if not GUARD_SCRIPT.is_file():
        print(
            f"[audit-pr] FAIL-CLOSED: leak guard not found at {GUARD_SCRIPT}",
            file=sys.stderr,
        )
        return 2, 0.0

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    started = time.monotonic()
    try:
        completed = subprocess.run(cmd, check=False)
    except OSError as exc:
        print(f"[audit-pr] FAIL-CLOSED: could not run guard: {exc}", file=sys.stderr)
        return 2, time.monotonic() - started
    return completed.returncode, time.monotonic() - started


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit with leak guard gate")
    parser.add_argument(
        "--report",
        default=str(DEFAULT_REPORT),
        help="Path to the leak guard report (must match the local runner path)",
    )
    args = parser.parse_args(argv)

    report_path = Path(args.report)
    guard_code, guard_duration = run_guard(report_path)

    if guard_code == 0:
        verdict = "PASS"
    elif guard_code == 1:
        verdict = "BLOCKED"
    else:
        verdict = "FAIL-CLOSED"

    print(
        f"[audit-pr] leak guard verdict={verdict} "
        f"exit={guard_code} duration={guard_duration:.3f}s report={report_path}"
    )

    if guard_code != 0:
        print(
            f"[audit-pr] aborting before opening PR: leak guard returned "
            f"{guard_code}; see report at {report_path}",
            file=sys.stderr,
        )
        return guard_code

    return 0


if __name__ == "__main__":
    sys.exit(main())
