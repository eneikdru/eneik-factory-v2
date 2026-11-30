#!/usr/bin/env python3
"""CI-side PR audit gate.

Runs the entity leak guard as a hard blocking step. Fail-closed: if the guard
is missing, not executable, or returns anything other than 0, this script
exits non-zero and points at the guard report path.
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


def _fail(message: str, code: int = 1) -> "NoReturn":
    print(f"[audit_pr] FAIL: {message}", file=sys.stderr)
    print(f"[audit_pr] guard report: {REPORT}", file=sys.stderr)
    sys.exit(code)


def run_guard() -> int:
    if not GUARD.is_file():
        _fail(f"leak guard not found at {GUARD}")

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
        _fail(f"could not execute leak guard: {exc}")
    duration = time.monotonic() - started

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode != 0:
        _fail(
            f"entity leak guard rejected the change (exit {completed.returncode})",
            code=completed.returncode if completed.returncode > 0 else 1,
        )

    print(f"[audit_pr] leak guard PASS in {duration:.3f}s; report: {REPORT}")
    return 0


def main(argv: list[str]) -> int:
    del argv
    return run_guard()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
