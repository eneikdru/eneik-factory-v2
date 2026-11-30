#!/usr/bin/env python3
"""PR audit gate: runs the blind leak guard as a hard blocking step.

Exit codes:
  0 = audit passed, PR step allowed
  1 = audit refused (leak detected)
  2 = usage/config error

The audit never prints a plaintext blocked name; it delegates to
entity_leak_guard, which reports only file path, line and hash prefix.
"""

from __future__ import annotations

import argparse
import os
import sys
from typing import Optional, Sequence

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="PR audit gate (leak guard).")
    parser.add_argument("--root", default=os.getcwd(), help="tree to audit")
    parser.add_argument(
        "--registry", default=guard.DEFAULT_REGISTRY, help="blocked-hash registry"
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)

    try:
        blocked = guard.load_blocked_hashes(args.registry)
    except guard.RegistryError as exc:
        print("audit_pr: %s" % exc, file=sys.stderr)
        return 2

    report = guard.scan(args.root, blocked)
    print(guard.format_report(report))

    if report.leaked:
        print("audit_pr: PR step REFUSED - leak guard blocked the change")
        return 1

    print("audit_pr: PR step allowed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
