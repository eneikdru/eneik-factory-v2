#!/usr/bin/env python3
"""PR audit entrypoint.

Runs the entity leak guard as a hard blocking gate before any PR is opened.
The gate fails closed: a missing guard, a disabled guard, or an unexpected
exit code all abort the audit with a non-zero exit.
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


def run_leak_guard(report_path: Path) -> int:
    """Invoke the leak guard and return its exit code.

    Fails closed (returns non-zero) when the guard is missing or disabled.
    """
    if os.environ.get("ENEIK_LEAK_GUARD_DISABLED") == "1":
        print(
            "audit_pr: entity leak guard is disabled via ENEIK_LEAK_GUARD_DISABLED; "
            "failing closed",
            file=sys.stderr,
        )
        return 2

    if not GUARD_SCRIPT.is_file():
        print(
            f"audit_pr: entity leak guard missing at {GUARD_SCRIPT}; failing closed",
            file=sys.stderr,
        )
        return 2

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    completed = subprocess.run(cmd, check=False)
    return completed.returncode


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Audit a change before opening a PR.")
    parser.add_argument(
        "--report",
        type=Path,
        default=DEFAULT_REPORT,
        help="Path to the leak guard report (default: build/leak-guard-report.json)",
    )
    args = parser.parse_args(argv)

    started = time.monotonic()
    exit_code = run_leak_guard(args.report)
    duration = time.monotonic() - started

    verdict = "pass" if exit_code == 0 else "fail"
    print(
        f"audit_pr: leak-guard verdict={verdict} exit={exit_code} "
        f"duration={duration:.3f}s report={args.report}"
    )

    if exit_code != 0:
        print(
            f"audit_pr: aborting before opening PR; see guard report at {args.report}",
            file=sys.stderr,
        )
        return exit_code

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
