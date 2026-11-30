#!/usr/bin/env python3
"""Blocking PR audit gate.

Runs the entity leak guard as a hard blocking step. Fails closed: if the guard
is missing, not executable, or returns an unexpected exit code, this script
exits non-zero instead of passing silently.

Exit codes:
    0  guard passed (clean change)
    1  guard detected a leak (blocked token)
    2  guard missing / disabled / unexpected exit code (fail closed)
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
REPORT = REPO_ROOT / "entity-leak-guard-report.json"


def _fail_closed(reason: str) -> int:
    print(f"[audit_pr] FAIL-CLOSED: {reason}", file=sys.stderr)
    print(f"[audit_pr] guard report: {REPORT}", file=sys.stderr)
    return 2


def main() -> int:
    if not GUARD.is_file():
        return _fail_closed(f"guard not found at {GUARD}")

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD), "--report", str(REPORT)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        return _fail_closed(f"guard could not be executed: {exc}")
    duration = time.monotonic() - started

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode == 0:
        print(
            f"[audit_pr] guard verdict: PASS (exit=0, duration={duration:.3f}s)"
        )
        print(f"[audit_pr] guard report: {REPORT}")
        return 0

    if completed.returncode == 1:
        print(
            f"[audit_pr] guard verdict: LEAK (exit=1, duration={duration:.3f}s)",
            file=sys.stderr,
        )
        print(f"[audit_pr] aborting before PR: see {REPORT}", file=sys.stderr)
        return 1

    return _fail_closed(
        f"guard returned unexpected exit code {completed.returncode}"
    )


if __name__ == "__main__":
    sys.exit(main())
