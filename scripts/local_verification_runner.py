#!/usr/bin/env python3
"""LocalVerificationRunner.

Mirrors the CI audit gate locally so a leaking change fails with the same exit
code and the same referenced report path as the CI path. Fails closed when the
guard is missing, disabled, or returns an unexpected exit code.
"""

from __future__ import annotations

import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
AUDIT = REPO_ROOT / "scripts" / "audit_pr.py"
REPORT = REPO_ROOT / "entity-leak-guard-report.json"


def main() -> int:
    if not AUDIT.is_file():
        print(
            f"[local-verify] FAIL-CLOSED: audit gate not found at {AUDIT}",
            file=sys.stderr,
        )
        print(f"[local-verify] guard report: {REPORT}", file=sys.stderr)
        return 2

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(AUDIT)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        print(
            f"[local-verify] FAIL-CLOSED: audit gate could not run: {exc}",
            file=sys.stderr,
        )
        print(f"[local-verify] guard report: {REPORT}", file=sys.stderr)
        return 2
    duration = time.monotonic() - started

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode == 0:
        print(
            f"[local-verify] guard verdict: PASS (exit=0, duration={duration:.3f}s)"
        )
        print(f"[local-verify] guard report: {REPORT}")
        return 0

    if completed.returncode == 1:
        print(
            f"[local-verify] guard verdict: LEAK (exit=1, duration={duration:.3f}s)",
            file=sys.stderr,
        )
        print(f"[local-verify] aborting: see {REPORT}", file=sys.stderr)
        return 1

    print(
        f"[local-verify] FAIL-CLOSED: audit gate returned unexpected exit code "
        f"{completed.returncode}",
        file=sys.stderr,
    )
    print(f"[local-verify] guard report: {REPORT}", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
