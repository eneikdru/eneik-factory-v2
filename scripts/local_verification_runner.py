#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI audit path: the entity leak guard is a hard blocking gate.
The runner fails closed when the guard is missing, disabled, or returns an
unexpected exit code, and reports the same exit code and report path as CI.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("build/leak-guard-report.json")


def run_leak_guard(report_path: Path) -> int:
    if os.environ.get("ENEIK_LEAK_GUARD_DISABLED") == "1":
        print(
            "local_verification_runner: entity leak guard is disabled via "
            "ENEIK_LEAK_GUARD_DISABLED; failing closed",
            file=sys.stderr,
        )
        return 2

    if not GUARD_SCRIPT.is_file():
        print(
            f"local_verification_runner: entity leak guard missing at {GUARD_SCRIPT}; "
            "failing closed",
            file=sys.stderr,
        )
        return 2

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    completed = subprocess.run(cmd, check=False)
    return completed.returncode


def main(argv: list[str] | None = None) -> int:
    report_path = DEFAULT_REPORT
    if argv:
        for i, arg in enumerate(argv):
            if arg == "--report" and i + 1 < len(argv):
                report_path = Path(argv[i + 1])

    started = time.monotonic()
    exit_code = run_leak_guard(report_path)
    duration = time.monotonic() - started

    verdict = "pass" if exit_code == 0 else "fail"
    print(
        f"local_verification_runner: leak-guard verdict={verdict} exit={exit_code} "
        f"duration={duration:.3f}s report={report_path}"
    )

    if exit_code != 0:
        print(
            f"local_verification_runner: verification failed; see guard report at "
            f"{report_path}",
            file=sys.stderr,
        )
        return exit_code

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
