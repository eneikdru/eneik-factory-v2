#!/usr/bin/env python3
"""PR audit entry point.

Runs the blind entity leak guard as a hard blocking gate. Any non-zero exit
from the guard blocks the PR audit.
"""

from __future__ import annotations

import subprocess
import sys
from typing import Iterable, List


def run_leak_guard(roots: Iterable[str]) -> int:
    cmd: List[str] = [sys.executable, "scripts/entity_leak_guard.py", *roots]
    completed = subprocess.run(cmd, check=False)
    return completed.returncode


def main(argv: Iterable[str] | None = None) -> int:
    roots = list(argv) if argv is not None else ["."]
    code = run_leak_guard(roots)
    if code != 0:
        print("audit_pr: entity leak guard blocked the PR", file=sys.stderr)
        return code
    print("audit_pr: entity leak guard passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
