#!/usr/bin/env python3
"""PR audit gate.

Runs the blocking gates that must pass before a PR may merge. Currently the
blind SHA-256 leak guard (scripts/entity_leak_guard.py) is a hard blocking
gate: a non-zero guard exit fails the audit.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from typing import List, Optional, Sequence

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
LEAK_GUARD = os.path.join(HERE, "entity_leak_guard.py")


def run_leak_guard(blocked_hashes: str, roots: Sequence[str]) -> int:
    cmd: List[str] = [sys.executable, LEAK_GUARD, "--blocked-hashes", blocked_hashes]
    for root in roots:
        cmd.extend(["--root", root])
    completed = subprocess.run(cmd, cwd=REPO_ROOT)
    return completed.returncode


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit gate")
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        help="Path to a JSON file (or inline JSON) of SHA-256 hex digests of blocked names",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        help="Root path to scan (repeatable). Defaults to the repository root.",
    )
    args = parser.parse_args(argv)

    roots = args.root or [REPO_ROOT]
    guard_rc = run_leak_guard(args.blocked_hashes, roots)
    if guard_rc != 0:
        print(f"audit_pr: entity_leak_guard failed with exit {guard_rc}", file=sys.stderr)
        return guard_rc

    print("audit_pr: all gates passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
