#!/usr/bin/env python3
"""PR audit entry point. Runs the entity leak guard as a hard blocking gate."""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent


def run_leak_guard(paths: list[str]) -> int:
    cmd = [sys.executable, str(HERE / "entity_leak_guard.py"), *paths]
    return subprocess.call(cmd)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit")
    parser.add_argument("paths", nargs="*", help="Files to audit")
    args = parser.parse_args(argv)

    rc = run_leak_guard(args.paths)
    if rc != 0:
        print("audit_pr: entity leak guard failed", file=sys.stderr)
        return rc
    print("audit_pr: all gates passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
