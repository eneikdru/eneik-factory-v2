#!/usr/bin/env python3
"""Local verification runner.

Runs the same blocking gates that CI runs, so a developer can reproduce a
CI failure locally. Currently the only gate is the blind SHA-256 leak guard.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from typing import List, Optional, Sequence, Tuple


def gate_leak_guard(root: str) -> Tuple[str, int]:
    guard = os.path.join(root, "scripts", "entity_leak_guard.py")
    if not os.path.isfile(guard):
        return ("leak_guard", 2)
    completed = subprocess.run([sys.executable, guard, "--root", root], check=False)
    return ("leak_guard", completed.returncode)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument("--root", default=os.getcwd(), help="repository root")
    args = parser.parse_args(argv)

    gates = [gate_leak_guard]
    results: List[Tuple[str, int]] = [gate(args.root) for gate in gates]

    failed = [name for name, code in results if code != 0]
    for name, code in results:
        status = "PASS" if code == 0 else f"FAIL({code})"
        print(f"{name}: {status}")
    if failed:
        print(f"verification: FAILED ({', '.join(failed)})", file=sys.stderr)
        return 1
    print("verification: PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
