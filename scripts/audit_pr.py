#!/usr/bin/env python3
"""PR audit gate.

Runs the blocking checks that must pass before a change may merge. Currently a
single hard gate: the blind SHA-256 entity leak guard. The guard is invoked as
a subprocess so its own exit code is authoritative.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path
from typing import Sequence

REPO_ROOT = Path(__file__).resolve().parent.parent
LEAK_GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"


def run_leak_guard(root: Path) -> int:
    """Run the leak guard as a blocking gate. Returns its exit code."""
    command = [
        sys.executable,
        str(LEAK_GUARD),
        "--root",
        str(root),
        "--blocked-hashes",
        str(BLOCKED_HASHES),
    ]
    completed = subprocess.run(command, check=False)
    return completed.returncode


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blocking PR audit gate.")
    parser.add_argument(
        "--root",
        default=str(REPO_ROOT),
        help="directory the leak guard scans (default: repository root)",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(args.root).resolve()

    if not LEAK_GUARD.is_file():
        print(f"audit_pr: leak guard not found at {LEAK_GUARD}", file=sys.stderr)
        return 2

    code = run_leak_guard(root)
    if code != 0:
        print("audit_pr: FAILED - entity leak guard gate did not pass", file=sys.stderr)
        return code

    print("audit_pr: PASSED - entity leak guard gate clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
