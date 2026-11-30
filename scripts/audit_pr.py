#!/usr/bin/env python3
"""PR audit entry point. Runs the blind leak guard as a hard blocking gate.

Usage:
    python3 scripts/audit_pr.py --blocked BLOCKED_HASHES.txt --scan build/test-logs

Exit codes:
    0  all gates passed
    1  a gate failed (blocking)
    2  usage or IO error
"""

import argparse
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
LEAK_GUARD = os.path.join(HERE, "entity_leak_guard.py")


def run_leak_guard(blocked, scan):
    command = [sys.executable, LEAK_GUARD, "--blocked", blocked, "--scan", scan]
    completed = subprocess.run(command, check=False)
    return completed.returncode


def main(argv=None):
    parser = argparse.ArgumentParser(description="PR audit gates")
    parser.add_argument("--blocked", required=True, help="file with one blocked hash token per line")
    parser.add_argument("--scan", required=True, help="file or directory to scan")
    args = parser.parse_args(argv)

    code = run_leak_guard(args.blocked, args.scan)
    if code != 0:
        print("audit_pr: leak guard gate FAILED (exit %d)" % code, file=sys.stderr)
        return 1

    print("audit_pr: all gates passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
