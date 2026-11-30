#!/usr/bin/env python3
"""PR audit entry point. Runs the entity leak guard as a hard blocking gate."""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path
from typing import List


def run_leak_guard(blocked: Path, target: Path) -> int:
    guard = Path(__file__).resolve().parent / "entity_leak_guard.py"
    cmd = [sys.executable, str(guard), "--blocked", str(blocked), "--input", str(target)]
    result = subprocess.run(cmd, check=False)
    return result.returncode


def main(argv: List[str]) -> int:
    parser = argparse.ArgumentParser(description="PR audit")
    parser.add_argument("--blocked", required=True, help="Path to blocked hash list")
    parser.add_argument("--target", required=True, help="Path to text to audit")
    args = parser.parse_args(argv)

    code = run_leak_guard(Path(args.blocked), Path(args.target))
    if code != 0:
        print("audit_pr: entity leak guard FAILED (blocking)", file=sys.stderr)
        return code
    print("audit_pr: entity leak guard passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
