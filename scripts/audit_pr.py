#!/usr/bin/env python3
"""PR audit gate.

Runs the blind SHA-256 leak guard as a hard blocking gate. Any non-zero
exit from the guard blocks the PR.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from typing import Iterable, List

GUARD_SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="PR audit gate")
    parser.add_argument("--root", default=".", help="repository root (default: .)")
    parser.add_argument(
        "--blocked-hashes",
        default=os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
        help="JSON file containing blocked SHA-256 digests",
    )
    return parser


def run_leak_guard(root: str, blocked_hashes: str) -> int:
    command: List[str] = [
        sys.executable,
        GUARD_SCRIPT,
        "--root",
        root,
        "--blocked-hashes",
        blocked_hashes,
    ]
    completed = subprocess.run(command, check=False)
    return completed.returncode


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)

    blocked_path = args.blocked_hashes
    if not os.path.isabs(blocked_path):
        blocked_path = os.path.join(args.root, blocked_path)

    if not os.path.exists(blocked_path):
        print(
            f"audit_pr: blocked hash file not found: {blocked_path}",
            file=sys.stderr,
        )
        return 2

    code = run_leak_guard(args.root, blocked_path)
    if code != 0:
        print("audit_pr: BLOCKED by entity_leak_guard", file=sys.stderr)
        return code

    print("audit_pr: PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
