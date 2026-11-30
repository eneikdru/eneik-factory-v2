#!/usr/bin/env python3
"""PR audit gate.

Runs the blind SHA-256 leak guard as a hard blocking gate. Any non-zero
exit from the guard blocks the audit.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from typing import Optional, Sequence


def run_leak_guard(root: str) -> int:
    """Invoke the leak guard and return its exit code."""
    guard = os.path.join(root, "scripts", "entity_leak_guard.py")
    if not os.path.isfile(guard):
        print(f"error: leak guard not found at {guard}", file=sys.stderr)
        return 2
    completed = subprocess.run(
        [sys.executable, guard, "--root", root],
        check=False,
    )
    return completed.returncode


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit gate")
    parser.add_argument("--root", default=os.getcwd(), help="repository root")
    args = parser.parse_args(argv)

    guard_code = run_leak_guard(args.root)
    if guard_code != 0:
        print("audit: BLOCKED by leak guard", file=sys.stderr)
        return guard_code
    print("audit: leak guard passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
