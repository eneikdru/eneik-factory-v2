#!/usr/bin/env python3
"""Local verification runner.

Runs the same blocking gates locally that CI runs, so a developer cannot
merge a change that the leak guard would reject. The blind SHA-256 leak
guard is a hard blocking gate here as well.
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


class LocalVerificationRunner:
    """Runs local verification gates in order, stopping at the first failure."""

    def __init__(self, blocked_hashes: str, roots: Sequence[str]) -> None:
        self.blocked_hashes = blocked_hashes
        self.roots = list(roots)

    def _leak_guard_cmd(self) -> List[str]:
        cmd: List[str] = [sys.executable, LEAK_GUARD, "--blocked-hashes", self.blocked_hashes]
        for root in self.roots:
            cmd.extend(["--root", root])
        return cmd

    def run(self) -> int:
        completed = subprocess.run(self._leak_guard_cmd(), cwd=REPO_ROOT)
        if completed.returncode != 0:
            print(
                f"local_verification_runner: entity_leak_guard failed with exit {completed.returncode}",
                file=sys.stderr,
            )
            return completed.returncode
        print("local_verification_runner: all gates passed")
        return 0


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner")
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
    runner = LocalVerificationRunner(args.blocked_hashes, roots)
    return runner.run()


if __name__ == "__main__":
    sys.exit(main())
