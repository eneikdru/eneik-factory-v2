#!/usr/bin/env python3
"""Local verification runner.

Runs the same blocking gates that CI runs, in the same order, and reports the
same exit code and the same report path. The entity leak guard is a hard gate:
if the guard script is missing, not executable, or returns an unexpected exit
code, this runner fails closed instead of passing silently.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("build/entity-leak-guard-report.json")

# Exit codes the guard is allowed to produce.
GUARD_PASS = 0
GUARD_LEAK = 1
ALLOWED_GUARD_CODES = {GUARD_PASS, GUARD_LEAK}


def _fail_closed(reason: str, report_path: Path) -> int:
    print(f"[local-verification] FAIL-CLOSED: {reason}", file=sys.stderr)
    print(f"[local-verification] guard report: {report_path}", file=sys.stderr)
    return 2


def run_leak_guard(report_path: Path) -> int:
    if not GUARD_SCRIPT.is_file():
        return _fail_closed(f"guard script not found at {GUARD_SCRIPT}", report_path)

    report_path.parent.mkdir(parents=True, exist_ok=True)

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)],
            check=False,
        )
    except OSError as exc:
        return _fail_closed(f"guard could not be executed: {exc}", report_path)
    duration_ms = int((time.monotonic() - started) * 1000)

    code = completed.returncode
    if code not in ALLOWED_GUARD_CODES:
        return _fail_closed(
            f"guard returned unexpected exit code {code}", report_path
        )

    verdict = "PASS" if code == GUARD_PASS else "LEAK"
    print(
        f"[local-verification] entity_leak_guard verdict={verdict} "
        f"exit={code} duration_ms={duration_ms} report={report_path}"
    )
    if code != GUARD_PASS:
        print(
            f"[local-verification] blocked token detected; see {report_path}",
            file=sys.stderr,
        )
    return code


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
    parser.add_argument(
        "--report",
        default=os.environ.get("LEAK_GUARD_REPORT", str(DEFAULT_REPORT)),
        help="Path to the entity leak guard report.",
    )
    args = parser.parse_args(argv)

    report_path = Path(args.report)
    return run_leak_guard(report_path)


if __name__ == "__main__":
    raise SystemExit(main())
