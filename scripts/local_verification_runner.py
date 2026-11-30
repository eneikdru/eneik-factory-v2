#!/usr/bin/env python3
"""LocalVerificationRunner.

Runs the same entity leak guard gate as the CI path (scripts/audit_pr.py) so a
leaking change fails locally with the same exit code and the same referenced
report path. Fail-closed on missing/disabled/unexpected guard behaviour.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
AUDIT = REPO_ROOT / "scripts" / "audit_pr.py"
REPORT = REPO_ROOT / "target" / "entity-leak-guard-report.json"


def main() -> int:
    if not AUDIT.is_file():
        print(
            f"[local-verify] FAIL: audit_pr.py not found at {AUDIT}",
            file=sys.stderr,
        )
        print(f"[local-verify] See guard report: {REPORT}", file=sys.stderr)
        return 1

    completed = subprocess.run(
        [sys.executable, str(AUDIT)],
        cwd=str(REPO_ROOT),
        check=False,
    )

    if completed.returncode == 0:
        print("[local-verify] entity leak guard PASSED")
        print(f"[local-verify] guard report: {REPORT}")
        return 0

    print(
        f"[local-verify] FAIL: entity leak guard gate failed "
        f"(exit={completed.returncode})",
        file=sys.stderr,
    )
    print(f"[local-verify] See guard report: {REPORT}", file=sys.stderr)
    return completed.returncode


if __name__ == "__main__":
    sys.exit(main())
