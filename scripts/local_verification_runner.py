#!/usr/bin/env python3
"""Local verification runner.

Runs the blind SHA-256 leak guard as a hard blocking gate before any
other local verification step. The guard is invoked with the same
manifest and roots as the PR audit gate so there is a single
implementation covering all surfaces.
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
    parser = argparse.ArgumentParser(description="Local verification runner")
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
        print(
            "VERIFICATION FAIL: leak guard reported a blocked hash match",
            file=sys.stderr,
        )
        return leak_exit
    print("VERIFICATION OK: leak guard clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
