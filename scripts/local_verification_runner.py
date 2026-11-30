#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI build pipeline for local use. The entity leak guard is a hard
blocking gate: if the guard is missing, disabled, or returns an unexpected
exit code, this runner fails closed with the same exit code and the same
referenced report path that CI uses.

Exit codes:
  0  - all checks passed (guard verdict recorded)
  1  - a verification step failed (guard rejected the change)
  2  - the guard is missing, disabled, or returned an unexpected code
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


def _run_guard(report_path: Path) -> tuple[int, float]:
    """Run the leak guard and return (exit_code, duration_seconds).

    Fails closed: a missing guard script is treated as exit code 2.
    """
    if not GUARD_SCRIPT.is_file():
        print(
            f"[local-verify] FAIL-CLOSED: leak guard not found at {GUARD_SCRIPT}",
            file=sys.stderr,
        )
        return 2, 0.0

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    started = time.monotonic()
    try:
        completed = subprocess.run(cmd, check=False)
    except OSError as exc:
        print(f"[local-verify] FAIL-CLOSED: could not run guard: {exc}", file=sys.stderr)
        return 2, time.monotonic() - started
    duration = time.monotonic() - started
    return completed.returncode, duration


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument(
        "--report",
        default=str(DEFAULT_REPORT),
        help="Path to the leak guard report (must match the CI path)",
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="Skip the Maven build step (guard gate still runs)",
    )
    args = parser.parse_args(argv)

    report_path = Path(args.report)

    guard_code, guard_duration = _run_guard(report_path)
    if guard_code == 0:
        verdict = "PASS"
    elif guard_code == 1:
        verdict = "BLOCKED"
    else:
        verdict = "FAIL-CLOSED"

    print(
        f"[local-verify] leak guard verdict={verdict} "
        f"exit={guard_code} duration={guard_duration:.3f}s report={report_path}"
    )

    if guard_code != 0:
        print(
            f"[local-verify] aborting: leak guard returned {guard_code}; "
            f"see report at {report_path}",
            file=sys.stderr,
        )
        return guard_code

    if not args.skip_build:
        build = subprocess.run(["mvn", "-B", "verify"], check=False)
        if build.returncode != 0:
            print(
                f"[local-verify] build failed with exit {build.returncode}",
                file=sys.stderr,
            )
            return build.returncode

    print(
        f"[local-verify] OK: guard verdict={verdict} "
        f"duration={guard_duration:.3f}s report={report_path}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
