#!/usr/bin/env python3
"""PR audit gate.

Runs the blind SHA-256 leak guard as a hard blocking step. Any blocked
hash match fails the audit with a non-zero exit code.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path
from typing import Sequence


def run_leak_guard(manifest: Path, roots: Sequence[Path]) -> int:
    cmd = [sys.executable, str(Path(__file__).with_name("entity_leak_guard.py"))]
    cmd.extend(["--manifest", str(manifest)])
    for root in roots:
        cmd.extend(["--root", str(root)])
    completed = subprocess.run(cmd, check=False)
    return completed.returncode


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit gate")
    parser.add_argument(
        "--manifest",
        required=True,
        type=Path,
        help="JSON file with blocked SHA-256 digests",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        type=Path,
        help="Root path to scan (repeatable; defaults to repo root)",
    )
    args = parser.parse_args(argv)

    roots = args.root or [Path(".")]
    leak_exit = run_leak_guard(args.manifest, roots)
    if leak_exit != 0:
        print("AUDIT FAIL: leak guard reported a blocked hash match", file=sys.stderr)
        return leak_exit
    print("AUDIT OK: leak guard clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
