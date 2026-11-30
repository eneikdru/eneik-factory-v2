#!/usr/bin/env python3
"""Local verification runner. Invokes the entity leak guard as a blocking gate."""

import argparse
import subprocess
import sys


def run_leak_guard(root):
    return subprocess.call([sys.executable, "scripts/entity_leak_guard.py", "--root", root])


def main(argv=None):
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument("--root", default=".", help="repository root")
    args = parser.parse_args(argv)

    if run_leak_guard(args.root) != 0:
        print("LOCAL_VERIFICATION_FAILED: leak guard blocked", file=sys.stderr)
        return 1
    print("LOCAL_VERIFICATION_OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
