#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI gate in scripts/audit_pr.py so a leaking change fails locally
with the same exit code and the same referenced report path. Fail-closed on a
missing, disabled, or unexpectedly-behaving guard.
"""

from __future__ import annotations

import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
AUDIT_PR = REPO_ROOT / "scripts" / "audit_pr.py"
REPORT = REPO_ROOT / "target" / "entity-leak-guard-report.json"


def _fail(message: str, code: int = 1) -> "NoReturn":
    print(f"[local_verify] FAIL: {message}", file=sys.stderr)
    print(f"[local_verify] guard report: {REPORT}", file=sys.stderr)
    sys.exit(code)


def main(argv: list[str]) -> int:
    del argv
    if not AUDIT_PR.is_file():
        _fail(f"audit_pr.py not found at {AUDIT_PR}")

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(AUDIT_PR)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        _fail(f"could not execute audit_pr.py: {exc}")
    duration = time.monotonic() - started

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode != 0:
        _fail(
            f"audit_pr gate rejected the change (exit {completed.returncode})",
            code=completed.returncode if completed.returncode > 0 else 1,
        )

    print(f"[local_verify] gate PASS in {duration:.3f}s; report: {REPORT}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
