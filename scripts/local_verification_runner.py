#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI audit gate so that a leaking change fails locally with the same
exit code and the same referenced guard report path as the CI path.
"""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
AUDIT = REPO_ROOT / "scripts" / "audit_pr.py"


def main() -> int:
    if not AUDIT.is_file():
        print(
            f"[local-verify] BLOCKED: audit gate not found at {AUDIT}",
            file=sys.stderr,
        )
        return 2

    completed = subprocess.run(
        [sys.executable, str(AUDIT)],
        cwd=str(REPO_ROOT),
        check=False,
    )
    if completed.returncode != 0:
        print(
            f"[local-verify] FAILED with exit code {completed.returncode}",
            file=sys.stderr,
        )
        return completed.returncode

    print("[local-verify] entity leak guard gate PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
