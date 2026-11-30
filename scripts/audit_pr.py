#!/usr/bin/env python3
"""Blocking PR audit gate.

Invokes scripts/entity_leak_guard.py as a hard blocking step. The gate fails
closed: a missing guard, a disabled guard, or any exit code other than the
agreed success code aborts the run with a non-zero exit and a message that
points at the guard report path.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
REPORT = REPO_ROOT / "reports" / "entity_leak_guard.json"
GUARD_SUCCESS = 0
GUARD_LEAK = 1


def _fail(message: str, code: int) -> int:
    print(f"[audit_pr] BLOCKED: {message}", file=sys.stderr)
    print(f"[audit_pr] guard report: {REPORT}", file=sys.stderr)
    return code


def main() -> int:
    if not GUARD.is_file():
        return _fail(f"entity leak guard not found at {GUARD}", 2)

    REPORT.parent.mkdir(parents=True, exist_ok=True)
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
        return _fail(f"entity leak guard could not be executed: {exc}", 2)
    duration = time.monotonic() - started

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode == GUARD_SUCCESS:
        print(
            f"[audit_pr] entity leak guard PASSED in {duration:.3f}s "
            f"(report: {REPORT})"
        )
        return 0

    if completed.returncode == GUARD_LEAK:
        return _fail(
            "entity leak guard detected a blocked token in the change",
            GUARD_LEAK,
        )

    return _fail(
        f"entity leak guard returned unexpected exit code {completed.returncode}",
        2,
    )


if __name__ == "__main__":
    sys.exit(main())
