#!/usr/bin/env python3
"""Local verification runner: mirrors the CI audit_pr gate exactly.

Delegates to scripts/audit_pr.py so that the local path and the CI path share
the same exit code and the same guard report path. Fails closed when the guard
is missing, disabled, or returns an unexpected code.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
AUDIT_SCRIPT = REPO_ROOT / "scripts" / "audit_pr.py"
REPORT_PATH = REPO_ROOT / "build" / "reports" / "entity-leak-guard.json"

EXIT_GUARD_UNAVAILABLE = 2


def main() -> int:
    if not AUDIT_SCRIPT.is_file():
        print(f"audit_pr.py missing at {AUDIT_SCRIPT}; failing closed. report: {REPORT_PATH}", file=sys.stderr)
        return EXIT_GUARD_UNAVAILABLE

    completed = subprocess.run(
        [sys.executable, str(AUDIT_SCRIPT)],
        cwd=str(REPO_ROOT),
    )
    if completed.returncode == 0:
        print(f"local verification passed; guard report: {REPORT_PATH}")
    else:
        print(f"local verification failed with exit code {completed.returncode}; guard report: {REPORT_PATH}", file=sys.stderr)
    return completed.returncode


if __name__ == "__main__":
    sys.exit(main())
