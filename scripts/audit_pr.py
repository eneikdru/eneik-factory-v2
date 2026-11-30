#!/usr/bin/env python3
"""PR audit entrypoint. Runs the entity leak guard as a hard blocking gate."""

import argparse
import subprocess
import sys


def run_leak_guard(root):
    return subprocess.call([sys.executable, "scripts/entity_leak_guard.py", "--root", root])


def main(argv=None):
    parser = argparse.ArgumentParser(description="PR audit")
    parser.add_argument("--root", default=".", help="repository root")
    args = parser.parse_args(argv)

    leak_status = run_leak_guard(args.root)
    if leak_status != 0:
        print("AUDIT_FAILED: entity leak guard blocked the PR", file=sys.stderr)
        return 1
    print("AUDIT_OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
