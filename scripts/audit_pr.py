#!/usr/bin/env python3
"""CI-side PR audit gate.

Runs the entity leak guard as a hard blocking gate before a PR can be opened.
Fail-closed semantics: if the guard is missing, not executable, or returns an
unexpected exit code, this script exits non-zero.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
REPORT = REPO_ROOT / "target" / "entity-leak-guard-report.json"


def _fail(message: str, code: int = 1) -> int:
    print(f"[audit_pr] FAIL: {message}", file=sys.stderr)
    print(f"[audit_pr] See guard report: {REPORT}", file=sys.stderr)
    return code


def main() -> int:
    if not GUARD.is_file():
        return _fail(f"entity leak guard not found at {GUARD}")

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
        return _fail(f"could not execute entity leak guard: {exc}")
    duration_ms = int((time.monotonic() - started) * 1000)

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode == 0:
        print(f"[audit_pr] entity leak guard PASSED in {duration_ms} ms")
        print(f"[audit_pr] guard report: {REPORT}")
        return 0

    if completed.returncode == 1:
        return _fail(
            f"entity leak guard detected a blocked token (exit=1, {duration_ms} ms)"
        )

    return _fail(
        f"entity leak guard returned unexpected exit code {completed.returncode} "
        f"({duration_ms} ms); failing closed"
    )


if __name__ == "__main__":
    sys.exit(main())
