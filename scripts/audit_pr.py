#!/usr/bin/env python3
"""PR audit entrypoint.

Runs the entity leak guard as a hard blocking gate before any PR is opened.
The gate fails closed: a missing guard, a disabled guard, or an unexpected
exit code aborts the audit with a non-zero exit and points at the guard report.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("build/leak-guard-report.json")

# Exit codes the guard is allowed to return.
GUARD_PASS = 0
GUARD_LEAK = 1


def run_leak_guard(report_path: Path) -> int:
    """Invoke the leak guard and return its exit code.

    Fails closed: if the guard script is missing or not executable as a
    Python module, return a non-zero code instead of silently passing.
    """
    if not GUARD_SCRIPT.is_file():
        print(
            f"[audit_pr] FAIL: leak guard missing at {GUARD_SCRIPT}; "
            "refusing to open a PR without the blocking gate.",
            file=sys.stderr,
        )
        return 2

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    try:
        completed = subprocess.run(cmd, check=False)
    except OSError as exc:
        print(
            f"[audit_pr] FAIL: could not execute leak guard: {exc}",
            file=sys.stderr,
        )
        return 2

    code = completed.returncode
    if code == GUARD_PASS:
        print(f"[audit_pr] leak guard passed; report: {report_path}")
        return 0
    if code == GUARD_LEAK:
        print(
            f"[audit_pr] FAIL: leak guard detected a blocked token; "
            f"see report: {report_path}",
            file=sys.stderr,
        )
        return code

    print(
        f"[audit_pr] FAIL: leak guard returned unexpected exit code {code}; "
        f"failing closed. Report: {report_path}",
        file=sys.stderr,
    )
    return 2


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Audit a change before opening a PR.")
    parser.add_argument(
        "--report",
        default=os.environ.get("LEAK_GUARD_REPORT", str(DEFAULT_REPORT)),
        help="Path to the leak guard report file.",
    )
    args = parser.parse_args(argv)

    report_path = Path(args.report)
    return run_leak_guard(report_path)


if __name__ == "__main__":
    sys.exit(main())
